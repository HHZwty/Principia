package principia.mechanics;

import principia.Wrench;
import industry.foundation.Axis;
import industry.foundation.Pos;

import industry.core.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import static principia.mechanics.FactoryData.*;

/** One console per lower shaft. The upper knife is only another access point. */
final class CutterMenu extends AbstractContainerMenu {
    static final int NEXT=1, TAKE=2, START=4, STOP=5, MANUAL=6, AUTO=7;
    static final int STATUS=0, BRAKED=1, AUTOMATIC=2, FLOW=3, FEED_RPM=4, KNIFE_RPM=5,
            STOP_MM=6, PITCH=7, PROGRESS=9, STOCK=10, COUNT=13, INSIDE=14, FULL=17, STOCK_TAIL=18, INSIDE_TAIL=19;
    enum Status {
        EMPTY("空仓待料"), WAIT("等待对刀"), CUT("送料中"), BRAKE("制动停机"),
        STRUCTURE("检查上刀轴、轴向及四端支撑"), DRIVE("检查动力与齿轮啮合"), LOCKED("传动锁死"),
        STALL("停转 · 检查扭矩或共轴制动"), DIRECTION("旋向不符"), BLOCKED("出口受阻 · 检查下游"),
        SCRAP("下方余料口受阻"), INTERLOCK("区块联锁 · 用扳手检查");
        final String label;
        Status(String label) { this.label=label; }
    }
    private final SimpleContainerData data=new SimpleContainerData(INSIDE_TAIL+1);
    private final Inventory inv;
    private final ServerLevel server;
    private final Lane lane;
    private final BlockEntity original;
    private Steel selected;

    static void interact(ServerLevel level,BlockPos hit,Player player,ComponentType type,ItemStack held) {
        if (!player.isCreative()) { Wrench.say(player,"试玩面板仅限创造模式。"); return; }
        BlockPos at=type==ComponentType.KNIFE_ROTOR ? hit.below() : hit;
        if (type==ComponentType.KNIFE_ROTOR && !level.getBlockState(at).is(ComponentType.SHEAR_FEED.block.get())) {
            Wrench.say(player,"请在刀轴正下方安装同轴向的旋剪送料辊。"); return;
        }
        Workshop w=of(level).at(at);
        w.commit();
        if (!w.partsView().containsKey(pos(at))) return;
        Lane lane=Conveyor.lane(w,pos(at));
        if (player.isShiftKeyDown()) MillOutput.take(level,w,lane,null,player);
        else if (!held.isEmpty()) feed(level,w,lane,player,held);
        else player.openMenu(new SimpleMenuProvider((id,inv,owner)->new CutterMenu(id,inv,level,lane),
                Component.literal(w.cutLengthMm(lane)==0 ? "双轴旋剪" : "机械剪板机")));
    }
    private static boolean feed(ServerLevel level,Workshop w,Lane lane,Player player,ItemStack held) {
        Steel steel=Steel.read(held);
        int stop=w.cutLengthMm(lane);
        if (steel==null || steel.gauge()>Steel.MAX) Wrench.say(player,"刀具上限 20 mm，请先将热钢坯轧成板。");
        else if (stop>0 && steel.units()<stop*steel.gauge()) Wrench.say(player,"钢板短于当前定尺 %d mm。",stop);
        else if (of(level).stopped(lane.pos())) Wrench.say(player,"已制动，空手右键打开面板启动。");
        else if (w.batchDirection(lane)!=0) Wrench.say(player,"机内有料，空手右键查看，潜行空手取回。");
        else if (Conveyor.feed(level,w,lane,player,held)) return true;
        else Wrench.say(player,"未送料：%s。",status(level,w,lane,w.read(lane).orElseThrow()).label);
        return false;
    }
    CutterMenu(int id,Inventory inv) { this(id,inv,null,null); }
    private CutterMenu(int id,Inventory inv,ServerLevel server,Lane lane) {
        super(Mechanics.CUTTER_MENU.get(),id);
        this.inv=inv; this.server=server; this.lane=lane;
        original=server==null ? null : server.getBlockEntity(block(lane.pos()));
        addDataSlots(data);
        if (server!=null) update();
    }
    int value(int key) { return data.get(key); }
    Status status() { return Status.values()[value(STATUS)]; }
    private void number(int key,int n) { data.set(key,n&32767); data.set(key+1,n>>>15); }
    int number(int key) { return value(key)+(value(key+1)<<15); }
    private void plate(int key,Steel s) {
        data.set(key,s==null ? 0 : s.gauge()); number(key+1,s==null ? 0 : s.units());
        data.set(key==STOCK ? STOCK_TAIL : INSIDE_TAIL,s!=null && s.remnant()?1:0);
    }
    Steel plate(int key) {
        int g=value(key),u=number(key+1);
        return g>=Steel.MIN && g<=Steel.MAX && u>0 && u<=Steel.FULL ? new Steel(g,u,value(key==STOCK ? STOCK_TAIL : INSIDE_TAIL)!=0) : null;
    }
    // Include the displayed stock in the command so a stale click cannot feed the next size.
    static int feedCommand(Steel s) { return s==null ? -1 : (s.remnant()?1<<26:0)|(s.gauge()<<18)|s.units(); }
    private void choose(int stop,boolean next) {
        var sizes=new java.util.LinkedHashMap<Steel,Integer>();
        for (ItemStack stack:inv.items) {
            Steel s=Steel.read(stack);
            if (s!=null && s.gauge()<=Steel.MAX && s.units()>=stop*s.gauge()) sizes.merge(s,stack.getCount(),Integer::sum);
        }
        if (sizes.isEmpty()) selected=null;
        else if (next || !sizes.containsKey(selected)) {
            var options=new java.util.ArrayList<>(sizes.keySet());
            selected=options.get((options.indexOf(selected)+1)%options.size());
        }
        plate(STOCK,selected); data.set(COUNT,sizes.getOrDefault(selected,0));
    }
    private static Status status(ServerLevel level,Workshop w,Lane lane,Workshop.Reading r) {
        Pos p=lane.pos();
        if (of(level).stopped(p)) return Status.BRAKE;
        if (w.holdCause(p)!=null) return Status.INTERLOCK;
        int stop=w.cutLengthMm(lane);
        var rotary=stop==0 ? w.rotaryShear(lane) : null;
        Pos knife=p.offset(Axis.Y,1);
        if (rotary!=null && !rotary.assembled()) return Status.STRUCTURE;
        if (w.locked(p) || rotary!=null && w.locked(knife)) return Status.LOCKED;
        if (!w.powered(p) || rotary!=null && !rotary.powered()) return Status.DRIVE;
        if (w.speed(p)==0 || rotary!=null && w.speed(knife)==0) return Status.STALL;
        if (r.state()==Workshop.State.WRONG_DIRECTION || rotary!=null && rotary.pitchMm()==0) return Status.DIRECTION;
        if (r.state()==Workshop.State.OUTPUT_BLOCKED) {
            Steel s=r.piece().map(Steel::from).orElse(null);
            if (stop>0 && s!=null && s.units()>stop*s.gauge() && s.units()<2*stop*s.gauge()
                    && !MillOutput.clear(level,block(p).below())) return Status.SCRAP;
            return Status.BLOCKED;
        }
        if (r.piece().isEmpty()) return Status.EMPTY;
        return rotary!=null && r.state()==Workshop.State.WAITING ? Status.WAIT : Status.CUT;
    }
    private static int rpm(double speed) { return Math.clamp(Math.round(speed*300/Math.PI),-32767,32767); }
    private void update() {
        FactoryData factory=of(server);
        Pos p=lane.pos();
        Workshop w=factory.at(block(p));
        var r=w.read(lane).orElseThrow();
        int stop=w.cutLengthMm(lane), dir=w.batchDirection(lane);
        if (dir==0) dir=Conveyor.sign(w,lane);
        data.set(STATUS,status(server,w,lane,r).ordinal());
        data.set(BRAKED,factory.stopped(p)?1:0); data.set(AUTOMATIC,factory.automatic(p)?1:0);
        data.set(FLOW,dir*(lane.axis()==Axis.Z ? 1 : 2));
        data.set(FEED_RPM,rpm(w.speed(p)));
        data.set(KNIFE_RPM,stop==0 ? rpm(w.speed(p.offset(Axis.Y,1))) : 0);
        data.set(STOP_MM,stop);
        number(PITCH,stop==0 ? Math.clamp(Math.round(w.rotaryShear(lane).pitchMm()*10),0,1073741823) : stop*10);
        data.set(PROGRESS,(int)Math.round(r.progress()*1000));
        if (r.piece().isEmpty()) data.set(FULL,0);
        plate(INSIDE,r.piece().map(Steel::from).orElse(null));
        choose(stop,false);
    }
    @Override public boolean stillValid(Player player) {
        if (server==null) return true;
        BlockPos p=block(lane.pos());
        if (player!=inv.player || player.level()!=server || !player.isCreative() || !server.hasChunkAt(p)
                || player.distanceToSqr(p.getX()+.5,p.getY()+.5,p.getZ()+.5)>64 || original==null
                || original.isRemoved() || server.getBlockEntity(p)!=original) return false;
        Workshop w=of(server).at(p); w.commit();
        return w.read(lane).isPresent();
    }
    @Override public void broadcastChanges() {
        if (server!=null && stillValid(inv.player)) update();
        super.broadcastChanges();
    }
    @Override public boolean clickMenuButton(Player player,int id) {
        if (server==null || player.containerMenu!=this || !stillValid(player)) return false;
        FactoryData factory=of(server);
        Pos p=lane.pos(); Workshop w=factory.at(block(p));
        data.set(FULL,0);
        switch (id) {
            case NEXT -> choose(w.cutLengthMm(lane),true);
            case TAKE -> {
                if (w.batchDirection(lane)==0) return false;
                if (!MillOutput.take(server,w,lane,null,player)) {
                    data.set(FULL,1);
                    broadcastChanges();
                    return false;
                }
            }
            case START,STOP -> factory.stop(p,id==STOP);
            case AUTO,MANUAL -> factory.automatic(p,id==AUTO);
            default -> {
                if (selected==null || id!=feedCommand(selected)) return false;
                var stack=inv.items.stream().filter(s->selected.equals(Steel.read(s))).findFirst();
                if (stack.isEmpty() || !feed(server,w,lane,player,stack.get())) return false;
            }
        }
        broadcastChanges();
        return true;
    }
    @Override public ItemStack quickMoveStack(Player p,int i) { return ItemStack.EMPTY; }
}
