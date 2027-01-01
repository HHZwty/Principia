package principia;

import industry.core.Axis;
import industry.core.Lane;
import industry.core.Kind;
import industry.core.Part;
import industry.core.Nip;
import java.util.HashSet;
import industry.core.Pos;
import industry.core.Workshop;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Alpha boundary: one independent solver per chunk. Never load a chunk just to tick it. */
final class FactoryData extends SavedData {
    private static final Factory<FactoryData> FACTORY = new Factory<>(FactoryData::new, FactoryData::load);
    final Map<Workshop,LoadBench> profiles=new java.util.WeakHashMap<>();
    private final Map<Long,Workshop> cells = new HashMap<>();
    private final Map<Lane,MillControl> controls = new HashMap<>();
    // Only non-default switches need storage. A missing entry (including old saves) runs on auto.
    private final HashSet<Pos> manual=new HashSet<>(), stoppedCutters=new HashSet<>();
    boolean stopped(Pos p) { return stoppedCutters.contains(p); }
    boolean automatic(Pos p) { return !manual.contains(p); }
    boolean canReceive(Pos p) { return automatic(p) && !stopped(p); }
    void stop(Pos p,boolean brake) {
        if (brake) stoppedCutters.add(p); else stoppedCutters.remove(p);
        setDirty();
    }
    void automatic(Pos p,boolean enabled) {
        if (enabled) manual.remove(p); else manual.add(p);
        setDirty();
    }
    private void forgetCutter(Pos p) { manual.remove(p); stoppedCutters.remove(p); }
    MillControl control(Nip nip) { return controls.computeIfAbsent(Lane.of(nip),key -> new MillControl()); }
    static FactoryData of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,"principia_workshops");
    }
    static Pos pos(BlockPos p) { return new Pos(p.getX(),p.getY(),p.getZ()); }
    static BlockPos block(Pos p) { return new BlockPos(p.x(),p.y(),p.z()); }
    Workshop lookup(BlockPos p) { return cells.get(ChunkPos.asLong(p)); }
    MillControl lookup(Nip nip) { return controls.get(Lane.of(nip)); }
    Workshop at(BlockPos p) { return cells.computeIfAbsent(ChunkPos.asLong(p), key -> new Workshop()); }
    void loaded(BlockPos p,Part part) {
        // A chunk reload is not a new placement: keep the saved setpoint and ramp.
        if (part.cvt()!=null) {
            Part saved=at(p).partsView().get(pos(p));
            if (saved!=null && saved.cvt()!=null && saved.axis()==part.axis()
                    && saved.cvt().positiveOutput()==part.cvt().positiveOutput()) return;
        }
        place(p,part);
    }
    void place(BlockPos p, Part part) { at(p).place(pos(p),part); setDirty(); }
    void remove(BlockPos p) {
        Workshop w=at(p);
        if (w.partsView().containsKey(pos(p)) && w.partsView().get(pos(p)).isRoll()) {
            for (var nip:w.nips()) if (MillTool.contains(nip.a(),pos(p)) || MillTool.contains(nip.b(),pos(p)))
                controls.remove(Lane.of(nip));
        }
        forgetCutter(pos(p));
        w.remove(pos(p)); setDirty();
    }

    // Each nip keeps its gap, inventory and intake. Only a rigid shaft train shares a brake.
    void command(Workshop w,Nip source,MillControl.Mode mode) {
        for (Nip n:w.nips()) if (w.sameTrain(source,n)) control(n).mode=mode;
    }
    private void syncBrakes(Workshop w) {
        // Connecting an already reversed mill to another nip must not reverse the new train.
        for (Nip nip:w.nips()) {
            MillControl c=control(nip);
            if (c.reverse && w.sharedDrive(nip)) {
                c.reverse=false;
                c.mode=MillControl.Mode.EMERGENCY;
            }
        }
        for (Nip nip:w.nips()) {
            MillControl c=control(nip);
            if (c.mode==MillControl.Mode.RUN) continue;
            var mode=c.mode;
            boolean working=false;
            for (Nip other:w.nips()) if (w.sameTrain(nip,other)) {
                var peer=control(other).mode;
                if (peer==MillControl.Mode.EMERGENCY) mode=peer;
                if (peer==MillControl.Mode.STOP && mode!=MillControl.Mode.EMERGENCY) mode=peer;
                var state=w.read(Lane.of(other)).orElseThrow().state();
                working |= w.reserved(Lane.of(other)) || state!=Workshop.State.EMPTY && state!=Workshop.State.OUTPUT_BLOCKED;
            }
            if (mode==MillControl.Mode.FINISH && !working) mode=MillControl.Mode.STOP;
            command(w,nip,mode);
        }
    }

    private boolean transfer(ServerLevel level, Workshop w,Lane from,Lane out,Lane to,int sign,industry.core.Workpiece piece) {
        // A completed strip at a blocked mouth remains recoverable at its source, even
        // after a restart. A belt may not discharge backwards or coast through a brake.
        if (w.nipAt(from)==null && (w.speed(from.pos())==0 || Conveyor.sign(w,from)!=sign)) return false;
        if (to==null) return MillOutput.clear(level,block(out.pos()));
        Nip n=w.nipAt(to);
        if (n==null) return canReceive(to.pos()) && w.speed(to.pos())!=0 && Conveyor.sign(w,to)==sign;
        var c=control(n);
        // FINISH refuses new pieces, not the leading edge of a piece already in this train.
        boolean continuation=w.nipAt(from)!=null && !out.equals(w.port(from,sign)) && w.sameTrain(w.nipAt(from),n);
        if (!c.auto || !c.ready(w,n,continuation) || c.sign(w,n)!=sign || Steel.from(piece)==null
                || Steel.gauge(piece)<=Math.round(w.gapM(to).orElseThrow()*10000)) return false;
        c.receiving(sign);
        return true;
    }

    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        FactoryData data = of(level);
        // Publish all pending placements/removals before reading either side of a seam.
        // Unloaded cells keep their saved topology and are never rebuilt from air.
        for (var entry:data.cells.entrySet()) {
            var cp=new ChunkPos(entry.getKey());
            if (level.getChunkSource().getChunkNow(cp.x,cp.z)!=null) entry.getValue().commit();
        }
        var iter = data.cells.entrySet().iterator();
        while (iter.hasNext()) {
            var entry = iter.next();
            ChunkPos cp = new ChunkPos(entry.getKey());
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x,cp.z);
            if (chunk == null) continue;
            Workshop w = entry.getValue();
            LoadBench profile=null;
            if (w.hasBench()) profile=data.profiles.computeIfAbsent(w,key->new LoadBench());
            else if (!data.profiles.isEmpty()) data.profiles.remove(w);
            long start=profile==null ? 0 : System.nanoTime();
            var stopped=new HashSet<Lane>();
            var edges=new java.util.ArrayList<Pos>();
            // Reconcile after reload or external block edits; never interpret unload as removal.
            for (Pos p : w.partsView().keySet()) {
                if (!(chunk.getBlockState(block(p)).getBlock() instanceof MachineBlock)) { data.forgetCutter(p); w.remove(p); }
                else {
                    if (data.stopped(p)) stopped.add(Conveyor.lane(w,p));
                    if (ChunkSafety.edge(p)) edges.add(p);
                }
            }
            w.commit();
            ChunkSafety.refresh(level,data,w,edges);
            data.syncBrakes(w);
            var reversed=new HashSet<Lane>();
            for (Nip nip:w.nips()) {
                MillControl c=data.control(nip);
                Lane lane=Lane.of(nip);
                if (c.mode==MillControl.Mode.STOP || c.mode==MillControl.Mode.EMERGENCY) stopped.add(lane);
                if (c.reverse) reversed.add(lane);
                if (w.ticks()%4==0) MillIntake.scan(level,w,nip,c);
            }
            if (w.ticks()%4==0) w.partsView().forEach((p,part)->{
                if (part.kind()==Kind.BELT || ((part.kind()==Kind.SHEAR || part.kind()==Kind.SHEAR_FEED) && data.canReceive(p)))
                    Conveyor.scan(level,w,p);
            });
            long solveStart=profile==null ? 0 : System.nanoTime();
            w.tickInterlocked(stopped,reversed,(from,out,to,sign,piece) -> data.transfer(level,w,from,out,to,sign,piece));
            long solveEnd=profile==null ? 0 : System.nanoTime();
            MillOutput.eject(level,w);
            data.setDirty();
            if (w.partsView().isEmpty() && w.pendingOutputs().isEmpty()) { iter.remove(); continue; }
            Map<Pos,Integer> indicators = data.indicators(w);
            for (Pos p : w.partsView().keySet()) {
                BlockPos at = block(p);
                if (chunk.getBlockState(at).getBlock() instanceof MachineBlock b && b.type.moving()
                        && chunk.getBlockEntity(at) instanceof Rotor rotor) rotor.publish(w.angle(p),w.speed(p),
                                b.type.horizontalFeed() ? Conveyor.icon(w,p) : indicators.getOrDefault(p,0));
            }
            if (profile!=null) profile.add(System.nanoTime()-start,solveEnd-solveStart);
        }
    }

    private Map<Pos,Integer> indicators(Workshop w) {
        var result = new HashMap<Pos,Integer>();
        for (var nip : w.nips()) {
            Lane lane=Lane.of(nip);
            MillControl c=control(nip);
            var reading=w.read(lane).orElseThrow();
            var pending=c.pending(w,nip);
            boolean finished=pending!=null || reading.state()==Workshop.State.OUTPUT_BLOCKED;
            var piece=pending==null ? reading.piece().orElse(null) : pending.piece();
            if (piece==null) continue;
            Steel stock=Steel.from(piece);
            int icon=stock==null ? 2 : stock.indicator();
            int side=(finished ? 1 : -1)*c.batchSign(nip);
            int code=icon*side*nip.feedSign();
            if (nip.normal()==Axis.Y) result.merge(lane.pos(),code,Integer::sum);
            else {
                // Two additional signed bytes, one per horizontal normal. Keep the legacy Y byte.
                int shift=nip.normal()==Axis.X ? 8 : 16;
                result.merge(lane.pos(),(code&255)<<shift,Integer::sum);
            }
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        CompoundTag regions = new CompoundTag();
        try {
            for (var entry : cells.entrySet()) regions.putByteArray(entry.getKey().toString(),entry.getValue().snapshot());
        } catch (IOException e) { throw new UncheckedIOException(e); }
        CompoundTag settings=new CompoundTag();
        for (var e:controls.entrySet()) {
            Lane l=e.getKey();
            settings.put(block(l.pos()).asLong()+":"+l.axis(),e.getValue().save());
        }
        tag.putLongArray("manualCutters",manual.stream().mapToLong(p->block(p).asLong()).toArray());
        tag.putLongArray("stoppedCutters",stoppedCutters.stream().mapToLong(p->block(p).asLong()).toArray());
        tag.put("controls",settings);
        tag.put("regions",regions);
        return tag;
    }
    private static FactoryData load(CompoundTag tag, HolderLookup.Provider lookup) {
        FactoryData data = new FactoryData();
        for (long p:tag.getLongArray("manualCutters")) data.manual.add(pos(BlockPos.of(p)));
        for (long p:tag.getLongArray("stoppedCutters")) data.stoppedCutters.add(pos(BlockPos.of(p)));
        CompoundTag settings=tag.getCompound("controls");
        for (String key:settings.getAllKeys()) {
            String[] parts=key.split(":");
            Lane l=new Lane(pos(BlockPos.of(Long.parseLong(parts[0]))),Axis.valueOf(parts[1]));
            data.controls.put(l,MillControl.load(settings.getCompound(key)));
        }
        CompoundTag regions = tag.getCompound("regions");
        try {
            for (String key : regions.getAllKeys()) data.cells.put(Long.parseLong(key),Workshop.restore(regions.getByteArray(key)));
        } catch (IOException e) { throw new UncheckedIOException(e); }
        return data;
    }
}
