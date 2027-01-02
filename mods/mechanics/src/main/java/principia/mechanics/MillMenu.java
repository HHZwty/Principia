package principia.mechanics;

import principia.Wrench;
import industry.core.Lane;
import industry.core.Nip;
import industry.core.Workshop;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import static principia.mechanics.FactoryData.*;

/** Clients only see synchronized numbers. Position, material and permissions stay on the server. */
final class MillMenu extends AbstractContainerMenu {
    static final int THIN=0, NORMAL=1, TAKE=2, FEED=3, START=4, STOP=5, ESTOP=6, RESET=7,
            REVERSE=8, AUTO=9, NEXT=10, SET=1000, STEP=20;
    static final int[] STEPS={-50,-10,-1,1,10,50};
    static final int GAP=0, PROGRESS=1, RPM=2, STATUS=3, OCCUPIED=4, STOCK=5, GAUGE=6,
            DEMAND=7, CAPACITY=8, MODE=9, REV=10, AUTOMATIC=11, STILL=12, SHARED=13,
            SUPPORT_X=14, SUPPORT_Y=15, SUPPORT_Z=16, FLOW=17, MISSING=18, UNITS_LO=19, UNITS_HI=20,
            RESERVED=21, RATIO=22, TARGET=23, TARGET_HI=24, STANDS=25, PAIR=26, REMNANT=27;
    enum Status {
        IDLE("待机"), RUNNING("轧制中"), STALLED("堵转 · 检查过载"), BROKEN("支撑缺失"),
        DRIVE("传动中断"), BLOCKED("出口被挡"), WRONG("检查旋向"), NO_GRIP("无法咬入"),
        STOPPED("停机"), EMERGENCY("急停锁定"), FINISH("收尾停机"),
        STRIP_WAIT("带头等待后架"), DUAL("连续咬入"), PILEUP("堆钢风险 · 后架慢"),
        TENSION("拉紧风险 · 后架快"), STRIP_STOPPED("连轧暂停"), INTERLOCK("区块联锁");
        final String label;
        Status(String label) { this.label=label; }
    }
    private Steel selection=Steel.BLANK;
    private final SimpleContainerData data = new SimpleContainerData(REMNANT+1);
    private final BlockPos roll;
    private final Inventory inv;
    private final ServerLevel server;
    private final Nip original;
    // A rebuilt roll pair can have identical geometry, even within one server tick.
    private final java.util.List<net.minecraft.world.level.block.entity.BlockEntity> segments=new java.util.ArrayList<>();

    static void open(ServerLevel level, BlockPos p, Player player, net.minecraft.world.phys.Vec3 hit) {
        if (!player.isCreative()) { Wrench.say(player,"试玩面板仅限创造模式。"); return; }
        Workshop w = of(level).at(p);
        w.commit();
        Nip nip = MillTool.find(w,p,hit);
        if (nip == null) { Wrench.say(player,"缺少配对轧辊，请检查平行辊和区块边界。"); return; }
        player.openMenu(new SimpleMenuProvider((id,inv,owner) -> new MillMenu(id,inv,level,p.immutable(),nip),
                Component.literal(MillTool.title(w,nip))));
    }
    MillMenu(int id, Inventory inv) { this(id,inv,null,null,null); }
    private MillMenu(int id, Inventory inventory, ServerLevel level, BlockPos p, Nip nip) {
        super(Mechanics.MILL_MENU.get(),id);
        inv=inventory; server=level; roll=p; original=nip;
        addDataSlots(data);
        if (level != null) {
            for (var assembly:java.util.List.of(nip.a(),nip.b()))
                for (int i=0;i<assembly.length();i++)
                    segments.add(level.getBlockEntity(block(assembly.start().offset(assembly.axis(),i))));
            update(of(level).at(p));
        }
    }
    int value(int key) { return data.get(key); }
    Status status() { return Status.values()[value(STATUS)]; }
    MillControl.Mode mode() { return MillControl.Mode.values()[value(MODE)]; }
    private ItemStack stock(Steel selected) {
        for (ItemStack stack : inv.items) if (selected.equals(Steel.read(stack))) return stack;
        return ItemStack.EMPTY;
    }
    private void choose(boolean next) {
        var sizes=new java.util.TreeSet<>(java.util.Comparator.comparingInt((Steel s) -> s.gauge()).thenComparingInt(Steel::units).thenComparing(Steel::remnant));
        for (ItemStack stack:inv.items) {
            Steel s=Steel.read(stack);
            if (s!=null) sizes.add(s);
        }
        if (sizes.isEmpty()) { selection=Steel.BLANK; return; }
        if (!next && sizes.contains(selection)) return;
        Steel lower=next ? sizes.lower(selection) : null;
        selection=lower==null ? sizes.last() : lower;
    }
    private boolean still(Workshop w) {
        return w.speed(original.a().start())==0 && w.speed(original.b().start())==0;
    }
    private static int torque(double n) { return (int)Math.min(32767,Math.round(Math.abs(n)/100)); }
    static Status status(Workshop w,Nip nip,MillControl c,Workshop.Reading reading,boolean pending,java.util.List<industry.foundation.Pos> missing) {
        Status status;
        var strip=w.strip(Lane.of(nip)).orElse(null);
        if (c.mode==MillControl.Mode.EMERGENCY) status=Status.EMERGENCY;
        else if (w.holdCause(nip.anchor())!=null) status=Status.INTERLOCK;
        else if (pending || reading.state()==Workshop.State.OUTPUT_BLOCKED) status=Status.BLOCKED;
        else if (!missing.isEmpty()) status=Status.BROKEN;
        else if (!w.powered(nip.a().start()) || !w.powered(nip.b().start())) status=Status.DRIVE;
        else if (c.mode==MillControl.Mode.STOP) status=Status.STOPPED;
        else if (c.sign(w,nip)==0) status=Status.WRONG;
        else if (strip!=null) status=stripStatus(strip.state());
        else if (c.mode==MillControl.Mode.FINISH && reading.state()==Workshop.State.EMPTY) status=Status.FINISH;
        else status=switch (reading.state()) {
            case EMPTY -> Status.IDLE;
            case WAITING, MOVING -> c.mode==MillControl.Mode.FINISH ? Status.FINISH : Status.RUNNING;
            case STRIP_WAIT -> Status.STRIP_WAIT;
            case STALLED -> Status.STALLED;
            case NO_GRIP, CLOSED_GAP -> Status.NO_GRIP;
            default -> Status.WRONG;
        };
        return status;
    }
    private static Status stripStatus(Workshop.State state) {
        return switch(state) {
            case PILEUP -> Status.PILEUP;
            case TENSION -> Status.TENSION;
            case DUAL -> Status.DUAL;
            case STRIP_WAIT -> Status.STRIP_WAIT;
            default -> Status.STRIP_STOPPED;
        };
    }
    private void update(Workshop w) {
        Lane lane=Lane.of(original);
        var c=of(server).control(original);
        var diagnosis=w.diagnose(lane).orElseThrow();
        var reading=diagnosis.reading();
        var out=c.pending(w,original);
        var strip=w.strip(lane).orElse(null);
        boolean reserved=w.reserved(lane);
        boolean busy=reserved || reading.piece().isPresent() || out!=null;
        data.set(RESERVED,reserved ? 1 : 0);
        data.set(RATIO,strip==null ? 0 : (int)Math.clamp(Math.round(strip.actualRatio()*1000),-32767,32767));
        // A fault may be several stands away. Do not infer its ratio from this gap.
        int target=strip==null ? 0 : (int)Math.round(strip.targetRatio()*1000);
        data.set(TARGET,target&32767); data.set(TARGET_HI,target>>>15);
        data.set(STANDS,strip==null ? 0 : strip.stands());
        data.set(PAIR,strip==null ? 0 : strip.pair());
        int gap=(int)Math.round(diagnosis.gapM()*10000);
        choose(false);
        boolean present=!stock(selection).isEmpty();
        Steel shown=reserved ? Steel.from(strip.section()) : out!=null ? Steel.from(out.piece()) : busy ? Steel.from(reading.piece().orElseThrow()) : selection;
        var shaft=diagnosis.shafts().getFirst();
        if (!busy) shaft=w.forecast(lane,selection.piece()).orElse(shaft);
        Status status=status(w,original,c,reading,out!=null,diagnosis.missingSupports());
        data.set(GAP,gap); data.set(GAUGE,shown==null ? 0 : shown.gauge());
        data.set(REMNANT,shown!=null && shown.remnant()?1:0);
        data.set(UNITS_LO,shown==null ? 0 : shown.units()&32767);
        data.set(UNITS_HI,shown==null ? 0 : shown.units()>>>15);
        double progress=reserved ? strip.consumedM()/strip.section().length() : reading.progress();
        data.set(PROGRESS,out!=null ? 100 : (int)Math.floor(progress*100+1e-9));
        data.set(RPM,(int)Math.min(32767,Math.round(Math.abs(w.speed(pos(roll)))*30/Math.PI)));
        data.set(STATUS,status.ordinal()); data.set(OCCUPIED,busy ? 1 : 0);
        data.set(STOCK,present ? selection.gauge() : 0);
        data.set(DEMAND,torque(shaft.requiredTorque())); data.set(CAPACITY,torque(shaft.signedStartingTorque()));
        data.set(MODE,c.mode.ordinal()); data.set(REV,c.reverse?1:0); data.set(AUTOMATIC,c.auto?1:0);
        data.set(STILL,still(w)?1:0); data.set(SHARED,w.sharedDrive(original)?1:0);
        data.set(FLOW,(busy ? c.batchSign(original) : c.sign(w,original))*(lane.axis().ordinal()+1));
        data.set(MISSING,diagnosis.missingSupports().size());
        if (!diagnosis.missingSupports().isEmpty()) {
            var p=diagnosis.missingSupports().getFirst();
            data.set(SUPPORT_X,p.x()-roll.getX()); data.set(SUPPORT_Y,p.y()-roll.getY()); data.set(SUPPORT_Z,p.z()-roll.getZ());
        }
    }
    @Override public boolean stillValid(Player player) {
        if (server == null) return true;
        if (player != inv.player || !player.isCreative() || player.level() != server || !server.hasChunkAt(roll)
                || player.distanceToSqr(roll.getX()+.5,roll.getY()+.5,roll.getZ()+.5)>64
                || !ComponentType.isRoll(server.getBlockState(roll))) return false;
        for (var segment:segments)
            if (segment==null || segment.isRemoved() || server.getBlockEntity(segment.getBlockPos())!=segment) return false;
        Workshop w=of(server).at(roll);
        w.commit();
        return w.nips().contains(original) && MillTool.touches(original,roll);
    }
    @Override public void broadcastChanges() {
        if (server != null && stillValid(inv.player)) update(of(server).at(roll));
        super.broadcastChanges();
    }
    @Override public boolean clickMenuButton(Player player,int id) {
        if (server == null || player.containerMenu!=this || !stillValid(player)) return false;
        Workshop w=of(server).at(roll);
        Lane lane=Lane.of(original);
        var factory=of(server);
        var c=factory.control(original);
        boolean busy=w.reserved(lane) || w.read(lane).orElseThrow().piece().isPresent() || c.pending(w,original)!=null;
        if (id==THIN || id==NORMAL || (id>=STEP && id<STEP+STEPS.length) || (id>=SET+Steel.MIN && id<=SET+Steel.MAX)) {
            int current=(int)Math.round(w.gapM(lane).orElseThrow()*10000);
            int g=id==THIN ? 100 : id==NORMAL ? 200 : id>=SET ? id-SET : current+STEPS[id-STEP];
            if (busy || g<Steel.MIN || g>Steel.MAX || !w.setGapM(lane,g/10000.0)) return false;
        } else switch (id) {
            case TAKE -> { if (w.reserved(lane) || !MillOutput.take(server,w,original,player)) return false; }
            case FEED -> {
                ItemStack stack=stock(selection);
                if (stack.isEmpty() || !MillTool.feed(server,player,w,original,stack)) return false;
            }
            case NEXT -> { if (busy) return false; choose(true); }
            case AUTO -> c.auto=!c.auto;
            case ESTOP -> factory.command(w,original,MillControl.Mode.EMERGENCY);
            case RESET -> {
                if (c.mode!=MillControl.Mode.EMERGENCY || !still(w)) return false;
                factory.command(w,original,MillControl.Mode.STOP);
            }
            case STOP -> {
                if (c.mode!=MillControl.Mode.RUN) return false;
                factory.command(w,original,MillControl.Mode.FINISH);
            }
            case START -> {
                if (c.mode==MillControl.Mode.EMERGENCY || (c.reverse && w.sharedDrive(original))) return false;
                factory.command(w,original,MillControl.Mode.RUN);
            }
            case REVERSE -> {
                if (busy || c.mode!=MillControl.Mode.STOP || !still(w) || (!c.reverse && w.sharedDrive(original))) return false;
                c.reverse=!c.reverse;
            }
            default -> { return false; }
        }
        factory.setDirty();
        broadcastChanges();
        return true;
    }
    @Override public ItemStack quickMoveStack(Player player,int index) { return ItemStack.EMPTY; }
}
