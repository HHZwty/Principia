package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
 * 读取只看上次已提交状态。commit、tick 和送料等写操作先应用方块编辑。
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
 * w.commit();
 * Lane entry = Lane.of(w.nips().get(0));
 * boolean accepted = w.feed(entry, 1, Workpiece.steel(0.1, 0.025, 1, 1050));
 * // 游戏每刻调用一次 w.tick()，通过 pendingOutputs() 查看、collect() 领取。
 * </pre>
 */
public final class Workshop implements industry.foundation.Checkpointable {
    public enum State {
        EMPTY, WAITING, MOVING, STALLED, WRONG_DIRECTION, NO_GRIP,
        CLOSED_GAP, UNSUPPORTED, OUTPUT_BLOCKED,
        STRIP_WAIT, DUAL, PILEUP, TENSION, STRIP_STOPPED
    }

    /** One owner; the intermediate section has passed the first nip, not the second.
     * Section and consumed length describe the local span. Speed ratios refer to
     * the first mismatched pair, otherwise the local pair (1-based from owner).
     * In-flight volume sums all occupied spans, not inventory copies. */
    public record StripReading(Lane owner, Lane downstream, State state, Workpiece section,
                               double spacingM, double consumedM, double actualRatio, double targetRatio,
                               int stands, int pair, double inFlightM3) {}

    public boolean reserved(Lane lane) {
        Station s=stations.get(lane);
        return s!=null && s.reserved();
    }

    public Optional<StripReading> strip(Lane lane) {
        Station s=stations.get(lane);
        return s==null ? Optional.empty() : Optional.ofNullable(s.strip(drive));
    }

    /** 载荷为加工所需的分离力（N），进度取 [0,1]。 */
    public record Reading(State state, double progress, double requiredForce, Optional<Workpiece> piece) {}

    public enum Reason { EXIT, DISMANTLED }

    /**
     * EXIT 的位置是出料后第一格，DISMANTLED 的位置是原通道。
     * itemId 为空时保留原始工件，不得丢弃或按默认配方生成物品。
     */
    public record Output(Lane location, Reason reason, Workpiece piece, Optional<String> itemId) {}

    private static final double DT = industry.foundation.SimulationStep.SECONDS;
    private final ProductCatalog catalog;
    private final Set<Pos> shifting = new HashSet<>();
    private final TreeMap<Pos, Part> parts = new TreeMap<>();
    // External dependencies are transient. The host recomputes them before each simulation step.
    private final Map<Pos,Pos> held=new HashMap<>();

    public Pos holdCause(Pos p) { return held.get(p); }

    private static void couple(Map<Pos,List<Pos>> links,Pos a,Pos b) {
        if (b==null || a.equals(b)) return;
        links.computeIfAbsent(a,k->new ArrayList<>()).add(b);
        links.computeIfAbsent(b,k->new ArrayList<>()).add(a);
    }

    /** Pause only affected trains, paired tools and any strip they currently share.
     * Keys are local components, values identify unavailable or unsupported external neighbours. */
    public void setInterlocks(Map<Pos,Pos> causes) {
        commit();
        held.clear();
        if (causes.isEmpty()) return;
        Map<Pos,List<Pos>> links=new HashMap<>();
        for (Station s:stations.values()) {
            Pos p=s.lane.pos();
            if (s.nip!=null) couple(links,p,s.nip.b().start());
            if (s.rotary!=null && s.rotary.assembled) couple(links,p,s.rotary.knife);
            couple(links,p,s.upstreamAnchor());
        }
        var queue=new java.util.ArrayDeque<Pos>();
        causes.forEach((p,cause)->drive.holdTrain(p,Objects.requireNonNull(cause),held,queue));
        while (!queue.isEmpty()) {
            Pos p=queue.remove();
            var neighbours=links.get(p);
            if (neighbours!=null) for (Pos q:neighbours) drive.holdTrain(q,held.get(p),held,queue);
        }
    }

    private final Map<Pos,Double> benchLoads=new LinkedHashMap<>();
    public boolean hasBench() { return !benchLoads.isEmpty(); }

    private final Map<Pos, Double> torques = new LinkedHashMap<>();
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
    private final Set<Pos> claimed = new HashSet<>();
    private final Set<Pos> replaced = new HashSet<>();
    private Map<Lane, Station> stations = new LinkedHashMap<>();
    private List<Nip> nips = List.of();
    private final DriveNetwork drive = new DriveNetwork();
    private Map<Pos, Part> edits = new LinkedHashMap<>();
    private int lastTouched;
    private long ticks;
    private final List<Tachometer> instruments = new ArrayList<>();

    /** 逻辑探头可与实体部件共用坐标，测量不改变惯量、扭矩和物料路径。 */
    public Tachometer watchSpeed(Pos source, Pos receiver, int periodTicks) {
        Tachometer probe = new Tachometer(source, receiver, periodTicks);
        commit();
        instruments.add(probe);
        probe.bind(parts.get(source), false);
        return probe;
    }

    public void detach(Tachometer probe) {
        if (instruments.remove(probe)) probe.bind(null, true);
    }

    public List<Tachometer> instruments() { return List.copyOf(instruments); }

    /** 存档是明确的提交点，不推进时间。加载新世界后重新获取探头和出料凭据。 */
    public byte[] snapshot() throws IOException {
        commit();
        return WorkshopIO.encode(this);
    }

    public static Workshop restore(byte[] data) throws IOException {
        return WorkshopIO.decode(data);
    }

    /** 同目录写入后原子替换。文件系统不支持原子替换时报告失败，保留原档。 */
    public void save(Path path) throws IOException {
        Path target = path.toAbsolutePath();
        Path temp = Files.createTempFile(target.getParent(),"principia-", ".tmp");
        try {
            Files.write(temp,snapshot());
            Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static Workshop load(Path path) throws IOException {
        return restore(Files.readAllBytes(path));
    }

    void writeTo(WorkshopIO.Writer out) throws IOException {
        out.catalog(catalog);
        out.writeLong(ticks);
        out.writeInt(parts.size());
        for (var entry : parts.entrySet()) {
            out.pos(entry.getKey());
            out.part(entry.getValue());
        }
        for (var entry : parts.entrySet()) {
            if (entry.getValue().kind()==Kind.FRAME) continue;
            var shaft = drive.snapshot(entry.getKey());
            out.writeDouble(shaft.offset()); out.writeDouble(shaft.referenceAngle());
            out.writeDouble(shaft.referenceSpeed()); out.writeBoolean(shaft.locked());
        }
        out.writeInt(stations.size());
        for (Station station : stations.values()) {
            out.lane(station.lane);
            out.station(station.snapshot());
        }
        out.writeInt(outputs.size());
        for (Output o : outputs) {
            out.lane(o.location()); out.writeUTF(o.reason().name()); out.piece(o.piece());
            out.writeUTF(o.itemId().orElse(""));
        }
        out.writeInt(residues.size());
        var bins = new ArrayList<>(residues.keySet());
        bins.sort(java.util.Comparator.comparing((Bin b) -> b.outlet.pos())
                .thenComparing(b -> b.outlet.axis()).thenComparing(Bin::itemId));
        for (Bin bin : bins) {
            out.lane(bin.outlet); out.writeUTF(bin.itemId); out.writeLong(residues.get(bin));
        }
        out.writeInt(instruments.size());
        for (Tachometer probe : instruments) {
            out.pos(probe.source()); out.pos(probe.receiver()); out.writeInt(probe.period());
            var sample = probe.latest();
            out.writeBoolean(sample.isPresent());
            if (sample.isPresent()) {
                out.writeLong(sample.get().tick()); out.writeDouble(sample.get().radiansPerSecond());
            }
        }
    }

    static Workshop readFrom(WorkshopIO.Reader in) throws IOException {
        Workshop w = new Workshop(in.catalog());
        w.ticks = in.readLong();
        if (w.ticks<0) throw new IOException("Invalid time");
        int size = in.count();
        for (int i=0; i<size; i++) w.place(in.pos(),in.part());
        w.commit();
        if (w.parts.size()!=size) throw new IOException("Duplicate position");
        for (var entry : w.parts.entrySet()) {
            if (entry.getValue().kind()!=Kind.FRAME)
                w.drive.restore(entry.getKey(),new DriveNetwork.Shaft(in.readDouble(),in.readDouble(),
                        in.readDouble(),in.readBoolean()));
        }
        if (in.count()!=w.stations.size()) throw new IOException("Station count changed");
        var strips=new LinkedHashMap<Station,Integer>();
        for (var station : w.stations.values()) {
            if (!station.lane.equals(in.lane())) throw new IOException("Station mismatch");
            var saved=in.station();
            station.restore(saved);
            if (saved.spans()>0) strips.put(station,saved.spans());
        }
        // Reservations are derived from the single saved owner, after restoring all gaps.
        strips.forEach(Station::restoreStrip);
        for (int i=in.count(); i>0; i--) {
            Lane lane = in.lane();
            Reason reason = Reason.valueOf(in.readUTF());
            Workpiece piece = in.piece();
            Optional<String> grade = reason==Reason.EXIT ? w.catalog.classify(piece) : Optional.empty();
            if (!grade.orElse("").equals(in.readUTF())) throw new IOException("Product mismatch");
            w.outputs.add(new Output(lane,reason,piece,grade));
        }
        for (int i=in.count(); i>0; i--) {
            Bin bin = new Bin(in.lane(),in.readUTF());
            long mg = in.readLong();
            var unit = w.catalog.standards().get(bin.itemId);
            if (mg<=0 || unit==null || mg>=unit.unitMg() || w.residues.put(bin,mg)!=null)
                throw new IOException("Invalid residue");
        }
        for (int i=in.count(); i>0; i--) {
            Tachometer probe = w.watchSpeed(in.pos(),in.pos(),in.readInt());
            if (in.readBoolean()) probe.restore(new Tachometer.Sample(in.readLong(),in.readDouble()),w.ticks);
        }
        return w;
    }

    public Workshop() {
        this(ProductCatalog.defaults());
    }

    public Workshop(ProductCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog);
    }

    // 现有机架只参与相邻轴承支撑及通道阻挡。保守排除邻接任何活动部件的情形。
    private boolean isolatedFrame(Pos p, Part part) {
        if (part.kind() != Kind.FRAME) return false;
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
        edits.put(Objects.requireNonNull(pos), part);
    }

    public void remove(Pos pos) {
        edits.put(Objects.requireNonNull(pos), null);
    }

    private static boolean affectsGeometry(Part part) {
        return part != null && (part.isRoll() || part.kind() == Kind.FRAME
                || part.kind() == Kind.BEARING || part.kind() == Kind.BELT || part.kind() == Kind.SHEAR
                || part.kind()==Kind.SHEAR_FEED || part.kind()==Kind.KNIFE_ROTOR);
    }

    /** 已提交部件的只读实时视图。遍历期间不可提交结构编辑。 */
    public Map<Pos, Part> partsView() { return java.util.Collections.unmodifiableMap(parts); }

    public long ticks() { return ticks; }
    public double angle(Pos pos) { return drive.angle(pos); }
    public int lastTouchedPositions() { return lastTouched; }

    /** 同一批内同坐标最后一次写入生效。已提交的结构在下一次提交前保持可读。 */
    public void commit() {
        if (edits.isEmpty()) return;
        footprint = null;
        Set<Pos> changed = new HashSet<>();
        boolean geometry = false;
        for (var entry : edits.entrySet()) {
            Pos pos = entry.getKey();
            Part part = entry.getValue();
            Part old = part == null ? parts.remove(pos) : parts.put(pos,part);
            if (Objects.equals(old,part)) continue;
            if (part!=null && part.kind()==Kind.LOAD_BENCH) {
                benchLoads.put(pos,part.maxTorque());
                // Switching only the brake setting leaves inertia, phase and topology intact.
                if (old!=null && old.kind()==Kind.LOAD_BENCH && old.axis()==part.axis()
                        && old.inertia()==part.inertia() && old.drag()==part.drag()) continue;
            } else if (old!=null && old.kind()==Kind.LOAD_BENCH) benchLoads.remove(pos);
            if (part!=null && part.cvt()!=null) trackShift(pos,part.cvt());
            else if (old!=null && old.cvt()!=null) shifting.remove(pos);
            if ((old == null && isolatedFrame(pos,part)) || (part == null && isolatedFrame(pos,old))) continue;
            if (old != null && !(part != null && old.kind()==part.kind()
                    && (old.kind()==Kind.MOTOR || old.kind()==Kind.CVT || old.kind()==Kind.PULLEY && old.radius()==part.radius())
                    && old.axis()==part.axis() && old.inertia()==part.inertia())) replaced.add(pos);
            changed.add(pos);
            geometry |= affectsGeometry(old) || affectsGeometry(part);
        }
        // 初始批量建厂后释放大表，避免之后每次孤立编辑都扫描其空桶。
        edits = new LinkedHashMap<>();
        lastTouched = changed.isEmpty() ? 0 : drive.update(parts,changed,replaced);
        if (changed.isEmpty()) return;
        if (geometry) rebuildStations();
        for (Tachometer probe : instruments)
            probe.bind(parts.get(probe.source()), replaced.contains(probe.source()));
        replaced.clear();
    }

    private void trackShift(Pos p,Cvt box) {
        if (box.ratio()!=box.target()) shifting.add(p);
        else shifting.remove(p);
    }

    public boolean setCvtTarget(Pos p,double target) {
        commit();
        Part part=parts.get(p);
        if (part==null || part.cvt()==null || part.cvt().locked() || !Cvt.valid(target)) return false;
        Cvt old=part.cvt(), box=new Cvt(old.positiveOutput(),old.ratio(),target,false);
        parts.put(p,part.withCvt(box));
        trackShift(p,box);
        return true;
    }

    public boolean lockCvt(Pos p,boolean locked) {
        commit();
        Part part=parts.get(p);
        if (part==null || part.cvt()==null) return false;
        Cvt b=part.cvt();
        parts.put(p,part.withCvt(new Cvt(b.positiveOutput(),b.ratio(),b.target(),locked)));
        return true;
    }

    // Reproject all changing constraints together, before applying this tick's brakes.
    private void prepareDrive(boolean interlocked) {
        commit();
        if (shifting.isEmpty()) return;
        for (Pos p:shifting) {
            if (held.containsKey(p)) continue;
            if (interlocked && !drive.powered(p) && !drive.locked(p)) continue;
            Part part=parts.get(p);
            place(p,part.withCvt(part.cvt().advance()));
        }
        commit();
    }

    private void rebuildStations() {
        nips = Geometry.detect(parts);
        Map<Lane, Station> fresh = new LinkedHashMap<>();
        for (Nip nip : nips) {
            Station station = new Station(nip);
            fresh.put(station.lane, station);
        }
        parts.forEach((pos, part) -> {
            if (part.kind() == Kind.BELT || part.kind() == Kind.SHEAR || part.kind()==Kind.SHEAR_FEED) {
                Station station = new Station(pos, part);
                if (part.kind()==Kind.SHEAR_FEED) station.rotary=new RotaryShear(parts,drive,pos,part);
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
        for (int side : new int[]{-1,1}) {
            Map<Lane,Station> mouths=new HashMap<>();
            for (Station station:stations.values()) {
                Lane mouth=station.mouth(-side,stations,parts);
                // Two inlets on exactly the same face are ambiguous: neither may take it.
                if (mouths.containsKey(mouth)) mouths.put(mouth,null); else mouths.put(mouth,station);
            }
            for (Station station:stations.values()) station.bind(side,station.mouth(side,stations,parts),mouths);
        }
        for (Station station:stations.values()) station.bindStrips();
        for (Station station:stations.values()) {
            if (!station.intact())
                outputs.add(new Output(station.lane,Reason.DISMANTLED,station.extract(),Optional.empty()));
        }
    }

    public Lane port(Lane lane,int side) {
        if (Math.abs(side)!=1) throw new IllegalArgumentException("port direction");
        return stations.get(lane).portLane(side);
    }
    public Lane receiver(Lane lane,int side) { return stations.get(lane).receiver(side); }
    public Nip nipAt(Lane lane) { return stations.get(lane).nip; }
    public int commandedSign(Pos pos) { return drive.startingSign(pos); }
    public int batchDirection(Lane lane) { return stations.get(lane).direction(); }

    public List<Nip> nips() {
        return nips;
    }

    /** Nip.gap() 描述几何开口，此处返回实际工作辊隙，单位 m。 */
    public java.util.OptionalDouble gapM(Lane lane) {
        Station station = stations.get(lane);
        return station != null && station.adjustable()
                ? java.util.OptionalDouble.of(station.gapM()) : java.util.OptionalDouble.empty();
    }

    public boolean setGapM(Lane lane, double gap) {
        commit();
        Station station = stations.get(lane);
        return station != null && station.setGapM(gap);
    }

    /** Mechanical reading only. Pitch is instantaneous, not a target or a promise. */
    public record ShearReading(boolean assembled, boolean powered, double pitchMm) {}
    public ShearReading rotaryShear(Lane lane) {
        RotaryShear r=stations.get(lane).rotary;
        if (r==null) throw new IllegalArgumentException("Not a rotary shear");
        return new ShearReading(r.assembled,r.powered(),r.pitchMm());
    }

    /** Zero for stations without an adjustable stop. Stops can only be changed while empty. */
    public int cutLengthMm(Lane lane) { return stations.get(lane).cutLengthMm(); }
    public boolean setCutLengthMm(Lane lane,int mm) {
        commit();
        Station station=stations.get(lane);
        return station!=null && station.setCutLengthMm(mm);
    }

    public List<Lane> lanes() {
        return List.copyOf(stations.keySet());
    }

    public double speed(Pos pos) {
        return drive.speed(pos);
    }

    public Optional<Diagnosis.Rating> rating(Pos p) { return drive.rating(p); }

    public boolean locked(Pos pos) {
        return drive.locked(pos);
    }

    public Optional<Reading> read(Lane lane) {
        return Optional.ofNullable(stations.get(lane)).map(Station::read);
    }

    /** Observe a committed rigid train without advancing time or changing any station. */
    public Optional<Diagnosis.Train> observe(Pos p) {
        Map<Pos,Double> loads = new LinkedHashMap<>(benchLoads);
        for (Station station : stations.values()) station.describeLoad(loads);
        return drive.observe(p,loads);
    }

    /** 按需采集排障读数，不触发结构编译、推进或工件交接。 */
    public Optional<Diagnosis> diagnose(Lane lane) {
        Station station = stations.get(lane);
        if (station == null) return Optional.empty();
        Map<Pos,Double> loads = new LinkedHashMap<>(benchLoads);
        for (Station other : stations.values()) other.describeLoad(loads);
        return Optional.of(station.diagnose(parts,drive,loads));
    }

    /** direction 为沿通道轴的 +1 或 -1。只有返回 true 时才允许从外部扣除输入。 */
    public boolean feed(Lane lane, int direction, Workpiece piece) {
        commit();
        Station station = stations.get(lane);
        return station != null && !held.containsKey(lane.pos()) && station.insert(Objects.requireNonNull(piece), direction);
    }

    /** 每次只尝试送入一件。返回 true 后由调用者扣除一件库存。 */
    public boolean feedOne(Lane lane, int direction, String itemId) {
        ProductCatalog.Standard unit = catalog.standards().get(itemId);
        return unit != null && feed(lane, direction, unit.one());
    }

    /** 只查看待交接批次，保留所有权。取用前需核对同一个 Output 实例。 */
    public List<Output> pendingOutputs() {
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
        return preview(expected).flatMap(offer -> confirm(offer, capacity));
    }

    /** 预览不扣料。凭据只能在当前世界、原始批次仍在且对应余量未变时确认。 */
    public record Offer(Output output, long previousMg, Receipt receipt) {}

    /** M1 的批量标准化接口。M2 游戏整件交接走 reclaim，绝不从余量结算钢板。 */
    public Optional<Offer> preview(Output expected) {
        int i = indexOfPending(expected);
        if (i < 0 || expected.reason() != Reason.EXIT || expected.itemId().isEmpty())
            return Optional.empty();
        String id = expected.itemId().orElseThrow();
        ProductCatalog.Standard unit = catalog.standards().get(id);
        if (unit == null) return Optional.empty();
        Bin bin = new Bin(expected.location(), id);
        long previous = residues.getOrDefault(bin,0L);
        if (expected.piece().material() == Workpiece.Material.STEEL) {
            // 落在分级公差内不等于可以无损还原为一件固定规格的钢板。
            Workpiece p = expected.piece();
            if (previous != 0 || p.massMg() != unit.unitMg() || p.width() != unit.widthM()
                    || Math.abs(p.thickness() - unit.thicknessM()) > 1e-12
                    || Math.abs(p.length() - unit.one().length()) > 1e-12) return Optional.empty();
        }
        long total = Math.addExact(expected.piece().massMg(), previous);
        long count = total / unit.unitMg();
        long left = total % unit.unitMg();
        Optional<Products> batch = count == 0 ? Optional.empty() : Optional.of(new Products(id, count));
        return Optional.of(new Offer(expected,previous,new Receipt(batch,left)));
    }

    public Optional<Receipt> confirm(Offer offer, long capacity) {
        if (capacity < 0) throw new IllegalArgumentException("negative capacity");
        Output expected = offer.output();
        if (preview(expected).filter(offer::equals).isEmpty()) return Optional.empty();
        if (offer.receipt().products().map(Products::count).orElse(0L)>capacity) return Optional.empty();
        Bin bin = new Bin(expected.location(),expected.itemId().orElseThrow());
        long left = offer.receipt().residueMg();
        if (left == 0) residues.remove(bin);
        else residues.put(bin, left);
        outputs.remove(indexOfPending(expected));
        return Optional.of(offer.receipt());
    }

    /** 手动退料，未完成时退还整批原料。 */
    public Optional<Workpiece> extract(Lane lane) {
        commit();
        Station station = stations.get(lane);
        return station == null ? Optional.empty() : Optional.ofNullable(station.extract());
    }

    private record Chunk(int x, int z) {
        static Chunk of(Pos p) { return new Chunk(p.x() >> 4, p.z() >> 4); }
    }
    private Set<Chunk> footprint;

    @FunctionalInterface public interface ChunkAvailability {
        boolean loaded(int chunkX, int chunkZ);
    }

    /**
     * One workshop per complete machine. Query a stable, non-loading chunk view before
     * applying edits or advancing time. A missing chunk is not a brake or a removal.
     * Callers must also suspend external inventory transfers while the machine is paused.
     */
    public boolean tickIfLoaded(ChunkAvailability chunks) {
        Objects.requireNonNull(chunks);
        if (footprint == null) {
            footprint = new HashSet<>();
            for (Pos p : parts.keySet()) footprint.add(Chunk.of(p));
        }
        for (Chunk c : footprint) if (!chunks.loaded(c.x(), c.z())) return false;
        for (Pos p : edits.keySet()) {
            Chunk c = Chunk.of(p);
            if (!footprint.contains(c) && !chunks.loaded(c.x(), c.z())) return false;
        }
        tick();
        return true;
    }

    public void tick() {
        tick(null);
    }

    /** 游戏用安全联锁。独立实验仍用 tick()，允许无动力惯性滑行。 */
    public void tickInterlocked() {
        tickInterlocked(Set.of(), Set.of());
    }

    /** Commands apply to the rigid components of both rolls, for this step only. */
    public void tickInterlocked(Set<Lane> stopped, Set<Lane> reversed) {
        tickInterlocked(stopped,reversed,null);
    }
    /** Checks each handoff or strip reservation before admission. Null receiver denotes an external outlet. */
    @FunctionalInterface public interface Transfer {
        boolean allow(Lane source,Lane outlet,Lane receiver,int direction,Workpiece piece);
    }
    public void tickInterlocked(Set<Lane> stopped, Set<Lane> reversed, Transfer transfer) {
        prepareDrive(true);
        for (Lane lane : stopped) {
            Station s=stations.get(lane);
            if (s==null || s.nip!=null) continue;
            drive.brake(lane.pos());
            if (s.rotary!=null && s.rotary.assembled) drive.brake(s.rotary.knife);
        }
        Set<Pos> ready = new HashSet<>();
        for (Nip nip : nips) {
            Lane lane = Lane.of(nip);
            if (stopped.contains(lane)) {
                drive.brake(nip.a().start()); drive.brake(nip.b().start());
            } else if (reversed.contains(lane)) {
                drive.reverse(nip.a().start()); drive.reverse(nip.b().start());
            }
            if (!nip.a().supported() || !nip.b().supported()
                    || !drive.powered(nip.a().start()) || !drive.powered(nip.b().start())) continue;
            for (RollAssembly roll : List.of(nip.a(), nip.b())) {
                for (int i = 0; i < roll.length(); i++) ready.add(roll.start().offset(roll.axis(), i));
            }
        }
        parts.forEach((p,part) -> {
            if (part.kind()==Kind.KNIFE_ROTOR) {
                Station lower=stations.get(new Lane(p.offset(Axis.Y,-1),part.axis()==Axis.X ? Axis.Z : Axis.X));
                if (lower==null || lower.rotary==null || !lower.rotary.assembled) drive.brake(p);
            }
            if ((part.isRoll() && !ready.contains(p)) || (part.kind() != Kind.FRAME && !drive.powered(p)))
                drive.brake(p);
        });
        tick(null,transfer,true);
    }

    /** 正转指令下两辊接触面的共同送料方向。未驱动、锁死或两面相向滑动时为 0。 */
    public int forwardFeedSign(Nip nip) {
        int a = drive.startingSign(nip.a().start());
        int b = drive.startingSign(nip.b().start());
        return a == -b ? a * nip.feedSign() : 0;
    }

    /** 两道的全部辊都在同一刚性传动链上时，共用启停指令。 */
    public boolean sameTrain(Nip n, Nip other) {
        Pos shaft = n.a().start();
        return n.equals(other) || (drive.connected(shaft, n.b().start())
                && drive.connected(shaft, other.a().start()) && drive.connected(shaft, other.b().start()));
    }

    /** A shared train needs a common reversing controller, not a local switch. */
    public boolean sharedDrive(Nip nip) {
        for (Nip other : nips) if (!other.equals(nip)) {
            for (RollAssembly a : List.of(nip.a(), nip.b()))
                for (RollAssembly b : List.of(other.a(), other.b()))
                    if (drive.connected(a.start(), b.start())) return true;
        }
        return false;
    }

    /** Static torque at the first shaft if the empty lane accepted this piece now. */
    public Optional<Diagnosis.Shaft> forecast(Lane lane, Workpiece input) {
        Station current = stations.get(lane);
        if (current == null || current.nip == null || current.occupied() || current.reserved()) return Optional.empty();
        Station trial = new Station(current.nip);
        if (!trial.setGapM(current.gapM()) || !trial.insert(input, current.nip.feedSign())) return Optional.empty();
        Map<Pos,Double> loads = new LinkedHashMap<>(benchLoads);
        for (Station station : stations.values()) station.describeLoad(loads);
        trial.describeLoad(loads);
        return Optional.of(drive.inspect(current.nip.a().start(), loads));
    }

    public boolean powered(Pos pos) { return drive.powered(pos); }

    private void eject(Lane outlet,Workpiece result) {
        outputs.add(new Output(outlet,Reason.EXIT,result,catalog.classify(result)));
    }

    /** 无渲染基准使用，常规 tick 不读取时钟。 */
    static final class Timings {
        long loadNs, driveNs, transportNs;
    }

    void tick(Timings timing) { prepareDrive(false); tick(timing,null,false); }
    private void tick(Timings timing,Transfer transfer,boolean safety) {
        long start = timing == null ? 0 : System.nanoTime();
        torques.clear();
        if (!benchLoads.isEmpty()) torques.putAll(benchLoads);
        if (!held.isEmpty()) {
            held.keySet().forEach(drive::brake);
            Transfer external=transfer;
            transfer=(from,out,to,sign,piece)->(to==null || !held.containsKey(to.pos()))
                    && (external==null || external.allow(from,out,to,sign,piece));
        }
        for (Station station : stations.values()) {
            if (held.containsKey(station.lane.pos())) continue;
            RotaryShear rotary=station.rotary;
            if (rotary!=null && !rotary.powered()) {
                drive.brake(station.lane.pos());
                if (rotary.assembled) drive.brake(rotary.knife);
            }
            station.load(torques);
        }
        long loaded = timing == null ? 0 : System.nanoTime();
        drive.step(DT, torques,safety);
        ticks++;
        for (int i = 0; i < instruments.size(); i++) instruments.get(i).update(ticks, drive);
        long solved = timing == null ? 0 : System.nanoTime();
        for (Station station : stations.values())
            if (!held.containsKey(station.lane.pos())) station.advance(drive, DT, transfer);
        // 所有工位完成本刻运动后再交接，防止一刻内跨过多道工序。
        claimed.clear();
        for (Station station : stations.values()) {
            if (!held.containsKey(station.lane.pos())) station.dispatch(parts,claimed,transfer,this::eject);
            // 下游已满、宽度不足或出口被实体占用时，成品留在原工位等待。
        }
        if (timing != null) {
            timing.loadNs = loaded - start;
            timing.driveNs = solved - loaded;
            timing.transportNs = System.nanoTime() - solved;
        }
    }

    /** 旧版仿真与回放使用，整批取走连续工件，不经过标准化。游戏库存请使用 collect。 */
    List<Output> drainOutputs() {
        commit();
        List<Output> result = List.copyOf(outputs);
        outputs.clear();
        return result;
    }
}
