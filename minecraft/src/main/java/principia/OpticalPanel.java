package principia;

import industry.optics.OpticalPart;
import industry.optics.OpticalWorld;
import industry.optics.Spectrum;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 服务端发给面板玩家的完整物理网络和当前分段视图；客户端只读显示。 */
record OpticalPanel(int containerId, BlockPos anchor, int fullState, int segmentState,
                    boolean fullUnstable, boolean segmentUnstable,
                    double fullEmitted, double fullAbsorbed, double fullBlocked,
                    double fullEscaped, double fullUnstableW,
                    double segEmitted, double segInflow, double segAbsorbed,
                    double segBlocked, double segEscaped, double segOutflow,
                    double segUnstableW, List<Row> rows, List<BlockPos> segmentMembers,
                    List<LinkRow> links, List<LinkRow> segmentLinks,
                    List<LinkRow> boundaries, boolean editable) implements CustomPacketPayload {
    record Row(BlockPos pos, int kind, int state, double level, double incident,
               double outgoing, double absorbed, double storedJ, boolean ready,
               boolean hasSample, long sampleAgeTicks, double samplePower, double spotRadius,
               double coefficient, int face, int turn, double heatCapacity, int samplePeriod,
               Spectrum emission, Spectrum response, String capability,
               double capPower, double capDose, boolean editable) {}

    record LinkRow(BlockPos from, int direction, Optional<BlockPos> hit, int distance,
                   double flux, int outcome, boolean breakpoint, int actionIndex,
                   boolean pending) {}

    private static final Type<OpticalPanel> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Principia.ID, "optical_panel"));
    static final int MAX_ROWS = 256;
    static final int MAX_LINKS = 2048;

    static final StreamCodec<FriendlyByteBuf, OpticalPanel> CODEC = StreamCodec.of((buf, panel) -> {
        buf.writeVarInt(panel.containerId);
        buf.writeBlockPos(panel.anchor);
        buf.writeByte(panel.fullState);
        buf.writeByte(panel.segmentState);
        buf.writeBoolean(panel.fullUnstable);
        buf.writeBoolean(panel.segmentUnstable);
        buf.writeDouble(panel.fullEmitted);
        buf.writeDouble(panel.fullAbsorbed);
        buf.writeDouble(panel.fullBlocked);
        buf.writeDouble(panel.fullEscaped);
        buf.writeDouble(panel.fullUnstableW);
        buf.writeDouble(panel.segEmitted);
        buf.writeDouble(panel.segInflow);
        buf.writeDouble(panel.segAbsorbed);
        buf.writeDouble(panel.segBlocked);
        buf.writeDouble(panel.segEscaped);
        buf.writeDouble(panel.segOutflow);
        buf.writeDouble(panel.segUnstableW);
        buf.writeVarInt(panel.rows.size());
        for (Row row : panel.rows) writeRow(buf, row);
        buf.writeVarInt(panel.segmentMembers.size());
        for (BlockPos pos : panel.segmentMembers) buf.writeBlockPos(pos);
        buf.writeVarInt(panel.links.size());
        for (LinkRow link : panel.links) writeLink(buf, link);
        buf.writeVarInt(panel.segmentLinks.size());
        for (LinkRow link : panel.segmentLinks) writeLink(buf, link);
        buf.writeVarInt(panel.boundaries.size());
        for (LinkRow link : panel.boundaries) writeLink(buf, link);
        buf.writeBoolean(panel.editable);
    }, buf -> {
        int container = buf.readVarInt();
        BlockPos anchor = buf.readBlockPos();
        int fullState = buf.readUnsignedByte();
        int segmentState = buf.readUnsignedByte();
        boolean fullUnstable = buf.readBoolean();
        boolean segmentUnstable = buf.readBoolean();
        double fullEmitted = buf.readDouble();
        double fullAbsorbed = buf.readDouble();
        double fullBlocked = buf.readDouble();
        double fullEscaped = buf.readDouble();
        double fullUnstableW = buf.readDouble();
        double segEmitted = buf.readDouble();
        double segInflow = buf.readDouble();
        double segAbsorbed = buf.readDouble();
        double segBlocked = buf.readDouble();
        double segEscaped = buf.readDouble();
        double segOutflow = buf.readDouble();
        double segUnstableW = buf.readDouble();
        int rowCount = buf.readVarInt();
        if (rowCount < 0 || rowCount > MAX_ROWS) throw new IllegalArgumentException("optics rows");
        List<Row> rows = new ArrayList<>(rowCount);
        for (int i = 0; i < rowCount; i++) rows.add(readRow(buf));
        int memberCount = buf.readVarInt();
        if (memberCount < 0 || memberCount > MAX_ROWS) throw new IllegalArgumentException("optics members");
        List<BlockPos> members = new ArrayList<>(memberCount);
        for (int i = 0; i < memberCount; i++) members.add(buf.readBlockPos());
        List<LinkRow> links = readLinks(buf);
        List<LinkRow> segmentLinks = readLinks(buf);
        List<LinkRow> boundaries = readLinks(buf);
        boolean editable = buf.readBoolean();
        return new OpticalPanel(container, anchor, fullState, segmentState, fullUnstable,
                segmentUnstable, fullEmitted, fullAbsorbed, fullBlocked, fullEscaped,
                fullUnstableW, segEmitted, segInflow, segAbsorbed, segBlocked, segEscaped,
                segOutflow, segUnstableW, List.copyOf(rows), List.copyOf(members),
                List.copyOf(links), List.copyOf(segmentLinks), List.copyOf(boundaries), editable);
    });

    private static List<LinkRow> readLinks(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_LINKS) throw new IllegalArgumentException("optics links");
        List<LinkRow> links = new ArrayList<>(count);
        for (int i = 0; i < count; i++) links.add(readLink(buf));
        return links;
    }

    private static void writeRow(FriendlyByteBuf buf, Row row) {
        buf.writeBlockPos(row.pos);
        buf.writeByte(row.kind);
        buf.writeByte(row.state);
        buf.writeDouble(row.level);
        buf.writeDouble(row.incident);
        buf.writeDouble(row.outgoing);
        buf.writeDouble(row.absorbed);
        buf.writeDouble(row.storedJ);
        buf.writeBoolean(row.ready);
        buf.writeBoolean(row.hasSample);
        if (row.hasSample) {
            buf.writeLong(row.sampleAgeTicks);
            buf.writeDouble(row.samplePower);
        }
        buf.writeDouble(row.spotRadius);
        buf.writeDouble(row.coefficient);
        buf.writeByte(row.face);
        buf.writeByte(row.turn);
        buf.writeDouble(row.heatCapacity);
        buf.writeVarInt(row.samplePeriod);
        writeSpectrum(buf, row.emission);
        writeSpectrum(buf, row.response);
        buf.writeUtf(row.capability, 64);
        buf.writeDouble(row.capPower);
        buf.writeDouble(row.capDose);
        buf.writeBoolean(row.editable);
    }

    private static Row readRow(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int kind = buf.readUnsignedByte();
        int status = buf.readUnsignedByte();
        double level = buf.readDouble();
        double incident = buf.readDouble();
        double outgoing = buf.readDouble();
        double absorbedHere = buf.readDouble();
        double stored = buf.readDouble();
        boolean ready = buf.readBoolean();
        boolean hasSample = buf.readBoolean();
        long sampleAgeTicks = hasSample ? buf.readLong() : 0;
        double samplePower = hasSample ? buf.readDouble() : 0;
        double spot = buf.readDouble();
        double coefficient = buf.readDouble();
        int face = buf.readByte();
        int turn = buf.readByte();
        double heatCapacity = buf.readDouble();
        int period = buf.readVarInt();
        Spectrum emission = readSpectrum(buf);
        Spectrum response = readSpectrum(buf);
        String capability = buf.readUtf(64);
        double capPower = buf.readDouble();
        double capDose = buf.readDouble();
        boolean editable = buf.readBoolean();
        return new Row(pos, kind, status, level, incident, outgoing, absorbedHere,
                stored, ready, hasSample, sampleAgeTicks, samplePower, spot, coefficient,
                face, turn, heatCapacity, period, emission, response,
                capability, capPower, capDose, editable);
    }

    private static void writeLink(FriendlyByteBuf buf, LinkRow link) {
        buf.writeBlockPos(link.from);
        buf.writeByte(link.direction);
        buf.writeNullable(link.hit.orElse(null), (out, pos) -> out.writeBlockPos(pos));
        buf.writeVarInt(link.distance);
        buf.writeDouble(link.flux);
        buf.writeByte(link.outcome);
        buf.writeBoolean(link.breakpoint);
        buf.writeVarInt(link.actionIndex + 1);
        buf.writeBoolean(link.pending);
    }

    private static LinkRow readLink(FriendlyByteBuf buf) {
        BlockPos from = buf.readBlockPos();
        int direction = buf.readUnsignedByte();
        BlockPos hit = buf.readNullable(in -> in.readBlockPos());
        int distance = buf.readVarInt();
        double flux = buf.readDouble();
        int outcome = buf.readUnsignedByte();
        boolean breakpoint = buf.readBoolean();
        int actionIndex = buf.readVarInt() - 1;
        boolean pending = buf.readBoolean();
        return new LinkRow(from, direction, Optional.ofNullable(hit), distance,
                flux, outcome, breakpoint, actionIndex, pending);
    }

    private static void writeSpectrum(FriendlyByteBuf buf, Spectrum spectrum) {
        for (int band = 0; band < Spectrum.BANDS; band++) buf.writeDouble(spectrum.band(band));
    }

    private static Spectrum readSpectrum(FriendlyByteBuf buf) {
        return new Spectrum(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    @Override
    public Type<OpticalPanel> type() {
        return TYPE;
    }

    private static volatile OpticalPanel latest;

    static OpticalPanel latest(int containerId) {
        OpticalPanel panel = latest;
        return panel != null && panel.containerId == containerId ? panel : null;
    }

    static void clear(int containerId) {
        OpticalPanel panel = latest;
        if (panel != null && panel.containerId == containerId) latest = null;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playToClient(TYPE, CODEC, (panel, ctx) -> latest = panel);
    }

    private static Row rowOf(OpticalWorld.Member member, boolean editable, long nowTicks) {
        OpticalPart part = member.part();
        OpticalWorld.Reading reading = member.reading();
        String capability = part.capability() == null ? "" : part.capability().name();
        double capPower = part.capability() == null ? 0 : part.capability().requiredPowerW();
        double capDose = part.capability() == null ? 0 : part.capability().requiredDoseJ();
        Optional<OpticalWorld.SensorSample> sample = reading.sample();
        return new Row(OpticalData.block(member.pos()), part.kind().ordinal(),
                reading.state().ordinal(), member.sourceLevel(),
                reading.incident().total(), reading.outgoing().total(),
                reading.absorbed().total(), reading.storedJ(), reading.ready(),
                sample.isPresent(), sample.map(value -> Math.max(0, nowTicks - value.tick())).orElse(0L),
                sample.map(value -> value.measured().total()).orElse(0.0),
                reading.spotRadiusM(), part.coefficient(),
                part.face() == null ? -1 : part.face().ordinal(),
                part.turn() == null ? -1 : part.turn().ordinal(),
                part.heatCapacityJPerK(), part.samplePeriodTicks(),
                part.emission(), part.response(), capability, capPower, capDose, editable);
    }

    static OpticalPanel of(int containerId, OpticalWorld world, OpticalWorld.Network full,
                           OpticalWorld.Segment segment, Set<Integer> pendingLinks,
                           Set<Integer> pendingBoundaries, boolean editable,
                           java.util.function.Predicate<BlockPos> rowEditable) {
        List<Row> rows = new ArrayList<>();
        for (OpticalWorld.Member member : full.members()) {
            rows.add(rowOf(member, rowEditable.test(OpticalData.block(member.pos())), world.ticks()));
        }
        List<BlockPos> segmentMembers = new ArrayList<>();
        for (OpticalWorld.Member member : segment.members()) segmentMembers.add(OpticalData.block(member.pos()));
        List<LinkRow> links = new ArrayList<>();
        for (OpticalWorld.Link link : full.links()) {
            links.add(new LinkRow(OpticalData.block(link.from()), link.direction().ordinal(),
                    link.hit().map(OpticalData::block), link.distance(), link.flux().total(),
                    link.outcome().ordinal(), world.isBreakpoint(link.from(), link.direction()), -1, false));
        }
        List<LinkRow> segmentLinks = new ArrayList<>();
        int linkIndex = 0;
        for (OpticalWorld.Link link : segment.links()) {
            segmentLinks.add(new LinkRow(OpticalData.block(link.from()), link.direction().ordinal(),
                    link.hit().map(OpticalData::block), link.distance(), link.flux().total(),
                    link.outcome().ordinal(), world.isBreakpoint(link.from(), link.direction()),
                    linkIndex, pendingLinks.contains(linkIndex)));
            linkIndex++;
        }
        // 一条构件连接可能有两个方向；面板把同一对构件之间的断点合并成一行，任一端都可取消。
        java.util.Map<String, LinkRow> merged = new java.util.LinkedHashMap<>();
        int boundaryIndex = 0;
        for (OpticalWorld.Boundary boundary : segment.boundaries()) {
            BlockPos from = OpticalData.block(boundary.from());
            BlockPos target = OpticalData.block(boundary.target());
            String key = from.compareTo(target) <= 0 ? from + "|" + target : target + "|" + from;
            LinkRow row = new LinkRow(from, boundary.direction().ordinal(), Optional.of(target), 0,
                    boundary.flux().total(), OpticalWorld.Outcome.TRANSMITTED.ordinal(), true,
                    boundaryIndex, pendingBoundaries.contains(boundaryIndex));
            LinkRow previous = merged.get(key);
            if (previous == null) merged.put(key, row);
            else {
                LinkRow chosen = row.flux() > previous.flux() ? row : previous;
                boolean pending = previous.pending() || row.pending();
                merged.put(key, new LinkRow(chosen.from(), chosen.direction(), chosen.hit(),
                        chosen.distance(), chosen.flux(), chosen.outcome(), true,
                        chosen.actionIndex(), pending));
            }
            boundaryIndex++;
        }
        List<LinkRow> boundaries = new ArrayList<>(merged.values());
        OpticalWorld.Balance fb = full.balance();
        OpticalWorld.SegmentBalance sb = segment.balance();
        int fullState = full.unstable() ? OpticalWorld.State.UNSTABLE.ordinal()
                : fb.emitted().total() > 0 ? OpticalWorld.State.LIT.ordinal()
                : OpticalWorld.State.DARK.ordinal();
        int segmentState = segment.unstable() ? OpticalWorld.State.UNSTABLE.ordinal()
                : sb.emitted().plus(sb.inflow()).total() > 0 ? OpticalWorld.State.LIT.ordinal()
                : OpticalWorld.State.DARK.ordinal();
        return new OpticalPanel(containerId, OpticalData.block(full.anchor()), fullState, segmentState,
                full.unstable(), segment.unstable(),
                fb.emitted().total(), fb.absorbed().total(), fb.blocked().total(),
                fb.escaped().total(), fb.unstable().total(),
                sb.emitted().total(), sb.inflow().total(), sb.absorbed().total(),
                sb.blocked().total(), sb.escaped().total(), sb.outflow().total(),
                sb.unstable().total(), List.copyOf(rows), List.copyOf(segmentMembers),
                List.copyOf(links), List.copyOf(segmentLinks), List.copyOf(boundaries), editable);
    }
}
