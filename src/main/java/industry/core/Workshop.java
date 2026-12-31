package industry.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * 单线程服务端入口。每个仿真区域持有一个实例，批量提交方块变化，再调用 tick()。
 * 读取拓扑或送料也会应用尚未提交的方块变化。
 *
 * <pre>
 * // 沿 X 的双辊，向 +Z 送料。上、下轴各有两个固定轴承，齿轮等速反转。
 * Workshop w = new Workshop();
 * for (int y = 0; y &lt; 2; y++) {
 *     w.place(new Pos(0, y, 0), Part.roll(Axis.X, 0.49, false));
 *     for (int x : new int[]{-1, 1}) {
 *         w.place(new Pos(x, y, 0), Part.bearing(Axis.X));
 *         w.place(new Pos(x, y, -1), Part.frame());
 *     }
 *     w.place(new Pos(-2, y, 0), Part.gear(Axis.X, 40));
 * }
 * w.place(new Pos(-3, 0, 0), Part.motor(Axis.X, 3, 40000));
 * Lane entry = Lane.of(w.nips().get(0));
 * boolean accepted = w.feed(entry, 1, Workpiece.steel(0.1, 0.025, 1, 1050));
 * // 游戏每刻调用一次 w.tick()，通过 pendingOutputs() 查看、collect() 领取。
 * </pre>
 */
public final class Workshop {
    public enum State {
        EMPTY, WAITING, MOVING, STALLED, WRONG_DIRECTION, NO_GRIP,
        CLOSED_GAP, UNSUPPORTED, OUTPUT_BLOCKED
    }

    /** 载荷为加工所需的分离力（N），进度取 [0,1]。 */
    public record Reading(State state, double progress, double requiredForce, Optional<Workpiece> piece) {}

    public enum Reason { EXIT, DISMANTLED }

    /**
     * EXIT 的位置是出料后第一格，DISMANTLED 的位置是原通道。
     * itemId 为空时保留原始工件，不得丢弃或按默认配方生成物品。
     */
    public record Output(Lane location, Reason reason, Workpiece piece, Optional<String> itemId) {}

    private static final double DT = 1.0 / 20;
    private final ProductCatalog catalog;
    private final TreeMap<Pos, Part> parts = new TreeMap<>();
    private final Map<Pos, Double> torques = new HashMap<>();
    private final List<Output> outputs = new ArrayList<>();
    private final Map<Bin, Long> residues = new HashMap<>();
    private record Bin(Lane outlet, String itemId) {}

    /** 与游戏物品栈对接时只传 ID 和数量。这里是整批数量，拆栈由库存端负责。 */
    public record Products(String itemId, long count) {
        public Products {
            Objects.requireNonNull(itemId);
            if (count < 1) throw new IllegalArgumentException("empty product batch");
        }
    }

    /** 出料凭据。没有完整成品时仅结转余量。 */
    public record Receipt(Optional<Products> products, long residueMg) {}
    private final Set<Pos> replaced = new HashSet<>();
    private Map<Lane, Station> stations = new LinkedHashMap<>();
    private List<Nip> nips = List.of();
    private DriveNetwork drive = new DriveNetwork(parts, Map.of());
    private boolean dirty;
    private long ticks;
    private final List<Tachometer> instruments = new ArrayList<>();

    /** 逻辑探头可与实体部件共用坐标，测量不改变惯量、扭矩和物料路径。 */
    public Tachometer watchSpeed(Pos source, Pos receiver, int periodTicks) {
        Tachometer probe = new Tachometer(source, receiver, periodTicks);
        instruments.add(probe);
        probe.bind(parts.get(source), false);
        return probe;
    }

    public void detach(Tachometer probe) {
        if (instruments.remove(probe)) probe.bind(null, true);
    }

    public Workshop() {
        this(ProductCatalog.defaults());
    }

    public Workshop(ProductCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog);
    }

    // 现有机架只参与相邻轴承支撑及通道阻挡。保守排除邻接任何活动部件的情形。
    private boolean isolatedFrame(Pos p, Part part) {
        if (dirty || part.kind() != Kind.FRAME) return false;
        for (Axis axis : Axis.values()) {
            for (int side = -1; side <= 1; side += 2) {
                Part next = parts.get(p.offset(axis, side));
                if (next != null && next.kind() != Kind.FRAME) return false;
            }
        }
        return true;
    }

    public void place(Pos pos, Part part) {
        Objects.requireNonNull(part);
        Part old = parts.put(pos, part);
        if (part.equals(old)) return;
        if (old == null && isolatedFrame(pos, part)) return;
        // 调节电机设定值沿用原转速。新部件从静止接入。
        if (old != null && !(old.kind() == Kind.MOTOR && part.kind() == Kind.MOTOR
                && old.axis() == part.axis() && old.inertia() == part.inertia())) {
            replaced.add(pos);
        }
        dirty = true;
    }

    public void remove(Pos pos) {
        Part old = parts.remove(pos);
        if (old != null && !isolatedFrame(pos, old)) {
            replaced.add(pos);
            dirty = true;
        }
    }

    private void rebuild() {
        if (!dirty) return;
        Map<Pos, Double> previous = drive.speeds();
        replaced.forEach(previous::remove);
        drive = new DriveNetwork(parts, previous);
        nips = Geometry.detect(parts);
        Map<Lane, Station> fresh = new LinkedHashMap<>();
        for (Nip nip : nips) {
            Station station = new Station(nip);
            fresh.put(station.lane, station);
        }
        parts.forEach((pos, part) -> {
            if (part.kind() == Kind.BELT) {
                Station station = new Station(pos, part);
                fresh.put(station.lane, station);
            }
        });
        // 保留未受影响的进度。拆掉或改造工作区，只返还一份当前实物。
        for (Station old : stations.values()) {
            Station now = fresh.get(old.lane);
            if (now != null && old.sameStructure(now)) {
                fresh.put(old.lane, old);
            } else if (old.occupied()) {
                outputs.add(new Output(old.lane, Reason.DISMANTLED, old.extract(), Optional.empty()));
            }
        }
        stations = fresh;
        // 在恢复旧工位之后绑定，防止路径仍指向已丢弃的临时工位。
        for (Station station : stations.values()) station.bind(stations, parts);
        for (Tachometer probe : instruments)
            probe.bind(parts.get(probe.source()), replaced.contains(probe.source()));
        replaced.clear();
        dirty = false;
    }

    public List<Nip> nips() {
        rebuild();
        return nips;
    }

    /** Nip.gap() 描述几何开口，此处返回实际工作辊隙，单位 m。 */
    public java.util.OptionalDouble gapM(Lane lane) {
        rebuild();
        Station station = stations.get(lane);
        return station != null && station.adjustable()
                ? java.util.OptionalDouble.of(station.gapM()) : java.util.OptionalDouble.empty();
    }

    public boolean setGapM(Lane lane, double gap) {
        rebuild();
        Station station = stations.get(lane);
        return station != null && station.setGapM(gap);
    }

    public List<Lane> lanes() {
        rebuild();
        return List.copyOf(stations.keySet());
    }

    public double speed(Pos pos) {
        rebuild();
        return drive.speed(pos);
    }

    public boolean locked(Pos pos) {
        rebuild();
        return drive.locked(pos);
    }

    public Optional<Reading> read(Lane lane) {
        rebuild();
        return Optional.ofNullable(stations.get(lane)).map(Station::read);
    }

    /** direction 为沿通道轴的 +1 或 -1。只有返回 true 时才允许从外部扣除输入。 */
    public boolean feed(Lane lane, int direction, Workpiece piece) {
        rebuild();
        Station station = stations.get(lane);
        return station != null && station.insert(Objects.requireNonNull(piece), direction);
    }

    /** 每次只尝试送入一件。返回 true 后由调用者扣除一件库存。 */
    public boolean feedOne(Lane lane, int direction, String itemId) {
        ProductCatalog.Standard unit = catalog.standards().get(itemId);
        return unit != null && feed(lane, direction, unit.one());
    }

    /** 只查看待交接批次，保留所有权。取用前需核对同一个 Output 实例。 */
    public List<Output> pendingOutputs() {
        rebuild();
        return List.copyOf(outputs);
    }

    public long residueMg(Lane outlet, String itemId) {
        return residues.getOrDefault(new Bin(outlet, itemId), 0L);
    }

    private int indexOfPending(Output expected) {
        for (int i = 0; i < outputs.size(); i++)
            if (outputs.get(i) == expected) return i;
        return -1;
    }

    /** 单独取回未达标工件、拆机退料或选择继续加工的原件。 */
    public Optional<Workpiece> reclaim(Output expected) {
        int i = indexOfPending(expected);
        return i < 0 ? Optional.empty() : Optional.of(outputs.remove(i).piece());
    }

    /**
     * 调用者先为指定 ID 预留 capacity 件空间。整批接收或保留原件，旧凭据不能重复领取。
     * 相同出口的同一规格共享余量。零件数表示只结转余量，不创建空堆叠。
     */
    public Optional<Receipt> collect(Output expected, long capacity) {
        if (capacity < 0) throw new IllegalArgumentException("negative capacity");
        int i = indexOfPending(expected);
        if (i < 0 || expected.reason() != Reason.EXIT || expected.itemId().isEmpty())
            return Optional.empty();
        String id = expected.itemId().orElseThrow();
        ProductCatalog.Standard unit = catalog.standards().get(id);
        if (unit == null) return Optional.empty();
        Bin bin = new Bin(expected.location(), id);
        long total = Math.addExact(expected.piece().massMg(), residues.getOrDefault(bin, 0L));
        long count = total / unit.unitMg();
        if (count > capacity) return Optional.empty();
        long left = total % unit.unitMg();
        Optional<Products> batch = count == 0 ? Optional.empty() : Optional.of(new Products(id, count));
        if (left == 0) residues.remove(bin);
        else residues.put(bin, left);
        outputs.remove(i);
        return Optional.of(new Receipt(batch, left));
    }

    /** 手动退料，未完成时退还整批原料。 */
    public Optional<Workpiece> extract(Lane lane) {
        rebuild();
        Station station = stations.get(lane);
        return station == null ? Optional.empty() : Optional.ofNullable(station.extract());
    }

    public void tick() {
        tick(null);
    }

    /** 无渲染基准使用，常规 tick 不读取时钟。 */
    static final class Timings {
        long loadNs, driveNs, transportNs;
    }

    void tick(Timings timing) {
        rebuild();
        long start = timing == null ? 0 : System.nanoTime();
        torques.clear();
        for (Station station : stations.values()) station.load(torques);
        long loaded = timing == null ? 0 : System.nanoTime();
        drive.step(DT, torques);
        ticks++;
        for (int i = 0; i < instruments.size(); i++) instruments.get(i).update(ticks, drive);
        long solved = timing == null ? 0 : System.nanoTime();
        for (Station station : stations.values()) station.advance(drive, DT);
        // 所有工位完成本刻运动后再交接，防止一刻内跨过多道工序。
        for (Station station : stations.values()) {
            Lane next = station.dispatch();
            if (next != null) {
                Workpiece result = station.extract();
                outputs.add(new Output(next, Reason.EXIT, result, catalog.classify(result)));
            }
            // 下游已满、宽度不足或出口被实体占用时，成品留在原工位等待。
        }
        if (timing != null) {
            timing.loadNs = loaded - start;
            timing.driveNs = solved - loaded;
            timing.transportNs = System.nanoTime() - solved;
        }
    }

    /** 旧版仿真与回放使用，整批取走连续工件，不经过标准化。游戏库存请使用 collect。 */
    public List<Output> drainOutputs() {
        rebuild();
        List<Output> result = List.copyOf(outputs);
        outputs.clear();
        return result;
    }
}
