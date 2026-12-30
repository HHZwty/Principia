package industry.core;

import java.util.Map;

import static industry.core.Workshop.State.*;

/** 一个辊隙或一格输送带，容量一批。工件整批通过后再提交变形，避免半成品被重复结算。 */
final class Station {
    final Lane lane;
    private final Nip nip;
    private final Part belt;
    private Deformation.Plan plan;
    private Workpiece piece;
    private double distance;
    private int direction;
    private Workshop.State state = EMPTY;

    Station(Nip nip) {
        this.lane = Lane.of(nip);
        this.nip = nip;
        this.belt = null;
    }

    Station(Pos pos, Part belt) {
        this.lane = new Lane(pos, belt.axis() == Axis.X ? Axis.Z : Axis.X);
        this.nip = null;
        this.belt = belt;
    }

    boolean occupied() { return piece != null; }
    boolean ready() { return state == OUTPUT_BLOCKED; }
    int direction() { return direction; }
    boolean sameStructure(Station other) {
        return java.util.Objects.equals(nip, other.nip) && java.util.Objects.equals(belt, other.belt);
    }

    void transferTo(Station next) {
        if (ready() && next.insert(piece, direction)) extract();
    }

    private double travel() {
        // 轧制按入口端送入的原料长度结算。输送带只移动一格。
        return nip == null ? 1 : piece.length();
    }

    Workshop.Reading read() {
        return new Workshop.Reading(state, ready() ? 1 : occupied() ? distance / travel() : 0,
                plan == null ? 0 : plan.force(), java.util.Optional.ofNullable(piece));
    }

    /** false 表示未接收，物料所有权留在上游。 */
    boolean insert(Workpiece input, int sign) {
        if (occupied() || input.width() > (nip == null ? 1 : nip.width())) return false;
        if (sign != -1 && sign != 1) throw new IllegalArgumentException("方向取 ±1");
        if (nip != null && nip.gap() > 0) {
            plan = Deformation.plan(input, nip.gap(), nip.a().radius(), nip.b().radius(),
                    nip.a().toothed(), nip.b().toothed());
        }
        piece = input;
        direction = sign;
        state = WAITING;
        return true;
    }

    Workpiece extract() {
        Workpiece taken = piece;
        piece = null;
        distance = 0;
        plan = null;
        state = EMPTY;
        return taken;
    }

    /** 先汇总全厂负载，再统一求解驱动。即使静止也施加负载，避免欠扭矩反复启停。 */
    void load(Map<Pos, Double> torques) {
        if (!occupied() || ready() || nip == null) return;
        if (plan == null) {
            state = CLOSED_GAP;
        } else if (!plan.bites()) {
            state = NO_GRIP;
        } else if (plan.force() > 0 && (!nip.a().supported() || !nip.b().supported())) {
            state = UNSUPPORTED;
        } else {
            torques.merge(nip.a().start(), plan.torqueA(), Double::sum);
            torques.merge(nip.b().start(), plan.torqueB(), Double::sum);
        }
    }

    void advance(DriveNetwork drive, double dt) {
        if (!occupied() || ready() || state == CLOSED_GAP || state == NO_GRIP || state == UNSUPPORTED)
            return;
        double velocity;
        if (nip == null) {
            int sign = belt.axis() == Axis.X ? 1 : -1;
            velocity = direction * sign * drive.speed(lane.pos()) * belt.radius();
        } else {
            double va = direction * nip.feedSign() * drive.speed(nip.a().start()) * nip.a().radius();
            double vb = -direction * nip.feedSign() * drive.speed(nip.b().start()) * nip.b().radius();
            // 以较慢一侧的线速度送料，速度差对应滑移。原型不模拟倒车退料。
            velocity = Math.min(va, vb);
        }
        if (velocity <= 1e-9) {
            state = velocity < -1e-9 ? WRONG_DIRECTION : STALLED;
            return;
        }
        state = MOVING;
        distance += velocity * dt;
        if (distance >= travel()) {
            if (plan != null) piece = plan.output();
            plan = null;
            state = OUTPUT_BLOCKED;
        }
    }
}
