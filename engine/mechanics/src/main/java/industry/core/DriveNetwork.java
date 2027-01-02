package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;
import industry.foundation.Port;
import industry.foundation.Connection;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/** 每个刚性连通分量只有一个转动自由度。所有轴的正方向均取对应坐标轴的正向。 */
final class DriveNetwork {
    private record Member(Rotor rotor, double ratio, double offset) {}
    private record Motion(double speed, double angle) {}

    private final Map<Pos, Member> members = new HashMap<>();
    private final ArrayList<Rotor> rotors = new ArrayList<>();

    /** 断开旧分量，沿新边吸收相邻分量，再从受影响的全部坐标重建，包含断轴两侧。 */
    int update(Map<Pos,Part> parts, Set<Pos> edited, Set<Pos> replaced) {
        Set<Pos> seeds = new TreeSet<>(edited);
        Map<Pos,Motion> previous = new HashMap<>();
        for (Pos p : edited) {
            unlink(p, seeds, previous, replaced);
            Part part = parts.get(p);
            if (part == null || part.kind() == Kind.FRAME) continue;
            for (Axis axis : Axis.values()) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    Pos q = p.offset(axis,sign);
                    if (!members.containsKey(q)) continue;
                    Part other = parts.get(q);
                    if (other != null && Connection.between(p,part,q,other,Port.Domain.ROTATION).isPresent())
                        unlink(q, seeds, previous, replaced);
                }
            }
        }
        for (Pos seed : seeds) {
            Part part = parts.get(seed);
            if (part == null || part.kind()==Kind.FRAME || members.containsKey(seed)) continue;
            build(seed, parts, previous);
        }
        return seeds.size();
    }

    private void unlink(Pos p, Set<Pos> seeds, Map<Pos,Motion> previous, Set<Pos> replaced) {
        Member old = members.get(p);
        if (old == null) return;
        // 各分量独立积分，交换末项可在常数时间内删除并保持数组紧凑。
        Rotor last = rotors.remove(rotors.size()-1);
        if (last != old.rotor) {
            last.slot = old.rotor.slot;
            rotors.set(last.slot,last);
        }
        for (Pos q : old.rotor.positions) {
            seeds.add(q);
            if (!replaced.contains(q)) previous.put(q, new Motion(speed(q),angle(q)));
            members.remove(q);
        }
    }

    private void build(Pos seed, Map<Pos, Part> parts, Map<Pos, Motion> previous) {
        Rotor rotor = new Rotor();
        Map<Pos, Double> ratios = new LinkedHashMap<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>();
        ratios.put(seed, 1.0);
        queue.add(seed);
        double scale = 1;
        while (!queue.isEmpty()) {
            Pos p = queue.removeFirst();
            Part part = parts.get(p);
            for (Axis axis : Axis.values()) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    Pos q = p.offset(axis, sign);
                    Part other = parts.get(q);
                    if (other == null) continue;
                    var link = Connection.between(p, part, q, other, Port.Domain.ROTATION);
                    if (!(link.orElse(null) instanceof Connection.Drive drive)) continue;
                    double next = ratios.get(p) * drive.ratio();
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
            double limit=part.ratedOmega()/Math.abs(r);
            if (limit<rotor.ceiling) {
                rotor.ceiling=limit;
                rotor.weakest=p;
            }
            Motion old = previous.get(p);
            members.put(p, new Member(rotor, r, old == null ? 0 : old.angle));
            rotor.inertia += part.inertia() * r * r;
            rotor.drag += part.drag() * r * r;
            if (old != null) momentum += part.inertia() * r * old.speed;
            if (part.kind() == Kind.MOTOR) rotor.addMotor(part, r);
        }
        if (!(rotor.inertia > 0) || !Double.isFinite(rotor.inertia)
                || !Double.isFinite(rotor.drag) || !Double.isFinite(rotor.stallTorque)
                || !Double.isFinite(momentum / rotor.inertia)) rotor.locked = true;
        rotor.omega = rotor.locked ? 0 : momentum / rotor.inertia;
        rotor.forward.prepare();
        rotor.reverse.prepare();
        rotor.positions = ratios.keySet().toArray(Pos[]::new);
        rotor.slot = rotors.size();
        rotors.add(rotor);
    }

    double speed(Pos p) {
        Member m = members.get(p);
        return m == null ? 0 : m.ratio * m.rotor.omega;
    }

    Optional<Diagnosis.Rating> rating(Pos p) {
        Member m=members.get(p);
        if (m==null || m.rotor.weakest==null || m.ratio==0) return Optional.empty();
        Rotor r=m.rotor;
        return Optional.of(new Diagnosis.Rating(r.weakest,r.ceiling*Math.abs(m.ratio),
                Math.abs(r.omega)/r.ceiling,r.loadFraction,r.governed));
    }

    boolean locked(Pos p) {
        Member m = members.get(p);
        return m != null && m.rotor.locked;
    }

    /** 统一折算到被检查的轴。可用值带方向，需求值为整个分量的静态阻力矩幅值。 */
    Diagnosis.Shaft inspect(Pos p, Map<Pos,Double> loads) {
        Member shaft = members.get(p);
        double demand = 0;
        for (Pos q : shaft.rotor.positions) {
            Double load = loads.get(q);
            if (load != null) demand += Math.abs(members.get(q).ratio) * load;
        }
        double r = shaft.ratio;
        return new Diagnosis.Shaft(p,speed(p),shaft.rotor.locked,
                r == 0 ? 0 : shaft.rotor.stallTorque/r,
                r == 0 ? 0 : demand/Math.abs(r));
    }

    // The reference rotor already includes every member's squared speed ratio.
    Optional<Diagnosis.Train> observe(Pos p, Map<Pos,Double> loads) {
        Member m=members.get(p);
        if (m==null) return Optional.empty();
        Rotor r=m.rotor;
        Diagnosis.Shaft shaft=inspect(p,loads);
        double squared=r.omega*r.omega;
        return Optional.of(new Diagnosis.Train(shaft,shaft.requiredTorque()*Math.abs(shaft.speed()),
                r.drag*squared, .5*r.inertia*squared));
    }

    double angle(Pos p) {
        Member m = members.get(p);
        return m == null ? 0 : m.offset + m.ratio * m.rotor.angle;
    }

    // 保留参考轴的原始浮点值，读档不再投影一遍动量。各轴只需另存安装相位。
    record Shaft(double offset, double referenceAngle, double referenceSpeed, boolean locked) {}

    Shaft snapshot(Pos p) {
        Member m = members.get(p);
        return new Shaft(m.offset, m.rotor.angle, m.rotor.omega, m.rotor.locked);
    }

    void restore(Pos p, Shaft shaft) {
        Member m = members.get(p);
        Rotor r = m.rotor;
        if (!Double.isFinite(shaft.offset) || !Double.isFinite(shaft.referenceAngle)
                || !Double.isFinite(shaft.referenceSpeed) || (shaft.locked && shaft.referenceSpeed != 0))
            throw new IllegalArgumentException("Invalid shaft state");
        if (r.positions[0].equals(p)) {
            if (r.locked && !shaft.locked) throw new IllegalArgumentException("Conflicting loop");
            r.omega = shaft.referenceSpeed;
            r.angle = shaft.referenceAngle;
            r.locked = shaft.locked;
        } else if (r.omega != shaft.referenceSpeed || r.angle != shaft.referenceAngle || r.locked != shaft.locked) {
            throw new IllegalArgumentException("Inconsistent shaft component");
        }
        members.put(p, new Member(r, m.ratio, shaft.offset));
    }

    // A safety brake applies to the whole rigid component for this step only.
    boolean powered(Pos p) {
        Member m = members.get(p);
        return m != null && !m.rotor.locked && m.rotor.stallTorque != 0;
    }

    // Direction at rest comes from the motor command and the signed gear ratio, not inertia.
    int startingSign(Pos p) {
        Member m = members.get(p);
        if (m == null || m.rotor.locked || m.ratio == 0) return 0;
        return (int)(Math.signum(m.rotor.stallTorque) * Math.signum(m.ratio));
    }

    // Each newly reached train is queued once, even for a long shaft.
    void holdTrain(Pos p,Pos cause,Map<Pos,Pos> held,java.util.ArrayDeque<Pos> queue) {
        Member m=members.get(p);
        if (m==null || held.containsKey(p)) return;
        for (Pos q:m.rotor.positions) {
            held.put(q,cause);
            queue.add(q);
        }
    }

    boolean connected(Pos a, Pos b) {
        Member x = members.get(a), y = members.get(b);
        return x != null && y != null && x.rotor == y.rotor;
    }

    // Reverse the motor command, not the observed angle or the load. Brake wins.
    void reverse(Pos p) {
        Member m = members.get(p);
        if (m != null) m.rotor.reversing = true;
    }

    void brake(Pos p) {
        Member m = members.get(p);
        if (m != null) m.rotor.braking = true;
    }

    void step(double seconds, Map<Pos, Double> resistingTorques, boolean safety) {
        if (!Double.isFinite(seconds) || seconds <= 0) throw new IllegalArgumentException("dt");
        for (var entry : resistingTorques.entrySet()) {
            double torque = entry.getValue();
            if (torque < 0 || !Double.isFinite(torque)) throw new IllegalArgumentException("torque");
            Member m = members.get(entry.getKey());
            if (m != null) m.rotor.resistance += Math.abs(m.ratio) * torque;
        }
        for (Rotor rotor : rotors) {
            rotor.governed=false;
            rotor.loadFraction=rotor.stallTorque==0 || rotor.braking ? 0 : rotor.resistance/Math.abs(rotor.stallTorque);
            if (rotor.braking) {
                rotor.omega = 0;
                rotor.braking = false;
            } else if (!rotor.locked) {
                rotor.integrate(seconds);
                // Dissipative governor on the single rigid DOF, before phase and workpiece travel.
                // No forced acceleration, gear slip, or additional steps at higher speed.
                if (safety && Math.abs(rotor.omega)>rotor.ceiling) {
                    rotor.omega=Math.copySign(rotor.ceiling,rotor.omega);
                    rotor.governed=true;
                }
                rotor.angle += rotor.omega * seconds;
            }
            rotor.reversing = false;
            rotor.resistance = 0;
        }
    }

    private static final class Rotor {
        int slot;
        final MotorCurve forward = new MotorCurve();
        final MotorCurve reverse = new MotorCurve();
        Pos[] positions;
        double omega, angle, inertia, drag, stallTorque, resistance;
        boolean locked, braking, reversing, governed;
        Pos weakest;
        double ceiling=Double.POSITIVE_INFINITY, loadFraction;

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
            double impulse = inertia * omega + dt * (reversing ? -stallTorque : stallTorque);
            double excess = Math.abs(impulse) - dt * resistance;
            if (excess <= 0) {
                omega = 0;
                return;
            }
            MotorCurve curve = (impulse > 0) != reversing ? forward : reverse;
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
