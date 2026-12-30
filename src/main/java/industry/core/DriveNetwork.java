package industry.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** 每个刚性连通分量只有一个转动自由度。所有轴的正方向均取对应坐标轴的正向。 */
final class DriveNetwork {
    private record Member(Rotor rotor, double ratio) {}

    private final Map<Pos, Member> members = new HashMap<>();
    private final List<Rotor> rotors = new ArrayList<>();

    DriveNetwork(Map<Pos, Part> parts, Map<Pos, Double> previousSpeeds) {
        for (Pos seed : new TreeSet<>(parts.keySet())) {
            if (parts.get(seed).kind() == Kind.FRAME || members.containsKey(seed)) continue;
            build(seed, parts, previousSpeeds);
        }
    }

    private static double ratio(Part a, Part b, Axis direction) {
        if (b == null || b.kind() == Kind.FRAME || a.axis() != b.axis()) return 0;
        if (direction == a.axis()) return 1;
        // 同一条水平皮带的各滚筒表面线速度相等。
        if (direction != Axis.Y && a.kind() == Kind.BELT && b.kind() == Kind.BELT)
            return a.radius() / b.radius();
        // 两齿轮节圆半径之和须等于相邻格的轴距。外啮合反转。
        if (a.kind() == Kind.GEAR && b.kind() == Kind.GEAR && a.teeth() + b.teeth() == 80)
            return -(double) a.teeth() / b.teeth();
        return 0;
    }

    private void build(Pos seed, Map<Pos, Part> parts, Map<Pos, Double> previousSpeeds) {
        Rotor rotor = new Rotor();
        Map<Pos, Double> ratios = new LinkedHashMap<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>();
        ratios.put(seed, 1.0);
        queue.add(seed);
        double scale = 1;
        while (!queue.isEmpty()) {
            Pos p = queue.removeFirst();
            for (Axis axis : Axis.values()) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    Pos q = p.offset(axis, sign);
                    double factor = ratio(parts.get(p), parts.get(q), axis);
                    if (factor == 0) continue;
                    double next = ratios.get(p) * factor;
                    // 极端传动比超出可计算范围时，锁定整个分量并继续标记相连部件。
                    if (!Double.isFinite(next) || next == 0) {
                        rotor.locked = true;
                        next = 1;
                    }
                    Double known = ratios.putIfAbsent(q, next);
                    if (known == null) {
                        scale = Math.max(scale, Math.abs(next));
                        queue.addLast(q);
                    } else if (Math.abs(known - next) > 1e-9 * Math.abs(known)) {
                        rotor.locked = true; // 刚性闭环的两个路径给出了矛盾速比
                    }
                }
            }
        }

        // 选最快轴为参考，避免 r² 放大惯量。重接时将旧速度投影到新约束上。
        double momentum = 0;
        for (var entry : ratios.entrySet()) {
            Pos p = entry.getKey();
            Part part = parts.get(p);
            double r = entry.getValue() / scale;
            if (r == 0) rotor.locked = true;
            members.put(p, new Member(rotor, r));
            rotor.inertia += part.inertia() * r * r;
            rotor.drag += part.drag() * r * r;
            momentum += part.inertia() * r * previousSpeeds.getOrDefault(p, 0.0);
            if (part.kind() == Kind.MOTOR) rotor.addMotor(part, r);
        }
        if (!(rotor.inertia > 0) || !Double.isFinite(rotor.inertia)
                || !Double.isFinite(rotor.drag) || !Double.isFinite(rotor.stallTorque)
                || !Double.isFinite(momentum / rotor.inertia)) rotor.locked = true;
        rotor.omega = rotor.locked ? 0 : momentum / rotor.inertia;
        rotor.forward.prepare();
        rotor.reverse.prepare();
        rotors.add(rotor);
    }

    double speed(Pos p) {
        Member m = members.get(p);
        return m == null ? 0 : m.ratio * m.rotor.omega;
    }

    boolean locked(Pos p) {
        Member m = members.get(p);
        return m != null && m.rotor.locked;
    }

    Map<Pos, Double> speeds() {
        Map<Pos, Double> copy = new HashMap<>();
        members.forEach((p, m) -> copy.put(p, m.ratio * m.rotor.omega));
        return copy;
    }

    void step(double seconds, Map<Pos, Double> resistingTorques) {
        if (!Double.isFinite(seconds) || seconds <= 0) throw new IllegalArgumentException("dt");
        for (Rotor rotor : rotors) rotor.resistance = 0;
        for (var entry : resistingTorques.entrySet()) {
            double torque = entry.getValue();
            if (torque < 0 || !Double.isFinite(torque)) throw new IllegalArgumentException("torque");
            Member m = members.get(entry.getKey());
            if (m != null) m.rotor.resistance += Math.abs(m.ratio) * torque;
        }
        for (Rotor rotor : rotors) if (!rotor.locked) rotor.integrate(seconds);
    }

    private static final class Rotor {
        final MotorCurve forward = new MotorCurve();
        final MotorCurve reverse = new MotorCurve();
        double omega, inertia, drag, stallTorque, resistance;
        boolean locked;

        void addMotor(Part motor, double r) {
            // 本地扭矩为限幅的线性调速器。目标为零时按 1 rad/s 达到额定制动力。
            double target = motor.targetSpeed();
            double limit = Math.abs(r) * motor.maxTorque();
            double start = Math.signum(target) * r * motor.maxTorque();
            double slope = limit * Math.abs(r) / (target == 0 ? 1 : Math.abs(target));
            stallTorque += start;
            forward.add(limit + start, slope);
            reverse.add(limit - start, slope);
        }

        void integrate(double dt) {
            // 隐式欧拉。若静摩擦能吸收全部净冲量则停住，负载本身不会把轴倒推。
            double impulse = inertia * omega + dt * stallTorque;
            double excess = Math.abs(impulse) - dt * resistance;
            if (excess <= 0) {
                omega = 0;
                return;
            }
            MotorCurve curve = impulse > 0 ? forward : reverse;
            double speed = curve.solve(excess, inertia + dt * drag, dt);
            if (!Double.isFinite(speed)) {
                locked = true;
                omega = 0;
            } else {
                omega = Math.copySign(speed, impulse);
            }
        }
    }

    /**
     * 给定转向后，每台电机相对堵转点的扭矩降为 min(斜率 × 速率, 最大降幅)。
     * 重建时按饱和速率排序，缓存尚未饱和的斜率和，运行时逐段求解一次方程。
     */
    private static final class MotorCurve {
        private record Ramp(double endSpeed, double drop, double slope) {}
        private final List<Ramp> ramps = new ArrayList<>();
        private double[] slopes;

        void add(double drop, double slope) {
            if (drop > 0 && slope > 0) ramps.add(new Ramp(drop / slope, drop, slope));
        }

        void prepare() {
            ramps.sort(Comparator.comparingDouble(Ramp::endSpeed));
            slopes = new double[ramps.size() + 1];
            for (int i = ramps.size() - 1; i >= 0; i--)
                slopes[i] = slopes[i + 1] + ramps.get(i).slope;
        }

        double solve(double excess, double base, double dt) {
            for (int i = 0; i < ramps.size(); i++) {
                Ramp ramp = ramps.get(i);
                double speed = excess / (base + dt * slopes[i]);
                if (speed <= ramp.endSpeed) return speed;
                excess -= dt * ramp.drop;
            }
            return Math.max(0, excess / base);
        }
    }
}
