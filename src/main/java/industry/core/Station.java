package industry.core;

import java.util.Map;

import static industry.core.Workshop.State.*;

/** 一个辊隙或一格输送带，容量一批。工件整批通过后再提交变形，避免半成品被重复结算。 */
final class Station implements IndustrialModule {
    private final Port.Material opening;
    private Route negative, positive;

    private record Route(Lane next, Station receiver, double widthM) {}

    @Override
    public Port port(Axis normal, int side, Port.Domain domain) {
        return normal == lane.axis() && domain == Port.Domain.MATERIAL ? opening : null;
    }

    void bind(Map<Lane, Station> stations, Map<Pos, Part> parts) {
        negative = route(-1, stations, parts);
        positive = route(1, stations, parts);
    }

    // null 表示阻塞，无 receiver 的通路才是真正的外部出口。
    private Route route(int sign, Map<Lane, Station> stations, Map<Pos, Part> parts) {
        Lane next = lane.next(sign);
        Station target = stations.get(next);
        if (target == null)
            return parts.containsKey(next.pos()) ? null : new Route(next, null, opening.widthM());
        var link = Connection.between(lane.pos(), this, next.pos(), target, Port.Domain.MATERIAL);
        return link.orElse(null) instanceof Connection.Passage p ? new Route(next,target,p.widthM()) : null;
    }
    final Lane lane;
    private final Nip nip;
    private double workingGapM;
    private final Part belt;
    private Deformation.Plan plan;
    private Workpiece piece;
    private double distance;
    private int direction;
    private Workshop.State state = EMPTY;

    Station(Nip nip) {
        this.workingGapM = nip.gap();
        this.opening = new Port.Material(nip.width(), Port.Direction.BOTH);
        this.lane = Lane.of(nip);
        this.nip = nip;
        this.belt = null;
    }

    Station(Pos pos, Part belt) {
        this.opening = new Port.Material(1, Port.Direction.BOTH);
        this.lane = new Lane(pos, belt.axis() == Axis.X ? Axis.Z : Axis.X);
        this.nip = null;
        this.belt = belt;
    }

    boolean occupied() { return piece != null; }
    double gapM() { return workingGapM; }
    record Snapshot(double gap, Workshop.State state, Workpiece piece, int direction, double distance) {}

    Snapshot snapshot() {
        return new Snapshot(workingGapM,state,piece,occupied() ? direction : 0,distance);
    }

    void restore(Snapshot s) {
        if (s.gap != workingGapM && !setGapM(s.gap)) throw new IllegalArgumentException("Invalid gap");
        if (s.state == EMPTY) {
            if (s.piece != null || s.direction != 0 || s.distance != 0)
                throw new IllegalArgumentException("Invalid empty station");
            return;
        }
        if (s.piece == null || !Double.isFinite(s.distance) || s.distance < 0
                || !insert(s.piece,s.direction)) throw new IllegalArgumentException("Invalid batch");
        state = s.state;
        distance = s.distance;
        if (ready()) plan = null; // 已经完成变形，阻塞期间禁止二次结算
        else if (distance >= travel()) throw new IllegalArgumentException("Bad progress");
    }
    boolean adjustable() { return nip != null; }

    /** 仅模拟压下行程，最大开口由辊径决定，不改变主轴中心的方块坐标。 */
    boolean setGapM(double gap) {
        if (occupied() || nip == null || !(gap >= 1e-6 && gap <= nip.gap())) return false;
        workingGapM = gap;
        return true;
    }
    boolean ready() { return state == OUTPUT_BLOCKED; }
    boolean sameStructure(Station other) {
        return java.util.Objects.equals(nip, other.nip) && java.util.Objects.equals(belt, other.belt);
    }

    Lane dispatch() {
        if (!ready()) return null;
        Route route = direction > 0 ? positive : negative;
        if (route == null || piece.width() > route.widthM()) return null;
        if (route.receiver() == null) return route.next();
        if (route.receiver().insert(piece, direction)) extract();
        return null;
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
        if (occupied() || input.width() > opening.widthM()) return false;
        if (sign != -1 && sign != 1) throw new IllegalArgumentException("方向取 ±1");
        if (nip != null && workingGapM > 0) {
            plan = Deformation.plan(input, workingGapM, nip.a().radius(), nip.b().radius(),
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
