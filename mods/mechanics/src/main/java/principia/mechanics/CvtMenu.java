package principia.mechanics;

import principia.Principia;
import principia.Wrench;
import industry.foundation.Pos;

import industry.core.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import static principia.mechanics.FactoryData.*;

final class CvtMenu extends AbstractContainerMenu {
    static final int APPLY=0, LOCK=1, UNLOCK=2;
    static final int READY=1, PROTECTED=2, CONFLICT=4, DRIVE=8, GOVERNED=16;
    private static final int CURRENT=0, TARGET=5, INPUT=10, LOAD=12, FLAGS=13;
    private final SimpleContainerData data=new SimpleContainerData(14);
    private final Player owner;
    private final ServerLevel level;
    private final BlockPos at;
    private final BlockEntity original;

    record Command(int menu,int action,double target) implements CustomPacketPayload {
        static final Type<Command> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(Principia.ID,"cvt_control"));
        static final StreamCodec<FriendlyByteBuf,Command> CODEC=StreamCodec.of((b,c)->{
            b.writeVarInt(c.menu); b.writeByte(c.action); b.writeDouble(c.target);
        },b->new Command(b.readVarInt(),b.readUnsignedByte(),b.readDouble()));
        @Override public Type<Command> type() { return TYPE; }
        static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("2").playToServer(TYPE,CODEC,(cmd,ctx)->cmd.handle(ctx.player()));
        }
        void handle(Player player) {
            if (!(player.containerMenu instanceof CvtMenu panel) || panel.containerId!=menu
                    || panel.level==null || !panel.stillValid(player)) return;
            var factory=of(panel.level);
            var w=factory.at(panel.at);
            Pos p=pos(panel.at);
            boolean changed=switch(action) {
                case APPLY -> w.setCvtTarget(p,target);
                case LOCK,UNLOCK -> w.lockCvt(p,action==LOCK);
                default -> false;
            };
            if (changed) { factory.setDirty(); panel.broadcastChanges(); }
        }
    }

    static void open(ServerLevel level,BlockPos at,Player player) {
        if (!player.isCreative()) { Wrench.say(player,"试玩面板仅限创造模式。"); return; }
        if (!level.mayInteract(player,at)) return;
        var w=of(level).at(at); w.commit();
        Part part=w.partsView().get(pos(at));
        if (part==null || part.cvt()==null) return;
        String dir=switch(CvtBlock.output(level.getBlockState(at))) {
            case EAST -> "东"; case WEST -> "西"; case NORTH -> "北";
            case SOUTH -> "南"; case UP -> "上"; case DOWN -> "下";
        };
        player.openMenu(new SimpleMenuProvider((id,inv,p)->new CvtMenu(id,inv,level,at),
                Component.literal("无级变速箱   /   青端朝"+dir)));
    }
    CvtMenu(int id,Inventory inv) { this(id,inv,null,null); }
    private CvtMenu(int id,Inventory inv,ServerLevel level,BlockPos at) {
        super(Mechanics.CVT_MENU.get(),id);
        this.level=level; this.at=at; owner=inv.player;
        original=level==null ? null : level.getBlockEntity(at);
        addDataSlots(data);
        if (level!=null) update();
    }
    // Preserve exact IEEE setpoints across signed-short menu slots, including 4/3.
    private void ratio(int index,double value) {
        long bits=Double.doubleToLongBits(value);
        for (int i=0;i<5;i++) data.set(index+i,(int)(bits>>>(15*i))&32767);
    }
    private double ratio(int index) {
        long bits=0;
        for (int i=0;i<5;i++) bits|=(long)data.get(index+i)<<(15*i);
        double n=Double.longBitsToDouble(bits);
        return Cvt.valid(n) ? n : 1;
    }
    double current() { return ratio(CURRENT); }
    double target() { return ratio(TARGET); }
    boolean flag(int flag) { return (data.get(FLAGS)&flag)!=0; }
    double input() { return (data.get(INPUT)+(data.get(INPUT+1)<<15))/10000.0; }
    double load() { return data.get(LOAD)/10.0; }
    private void update() {
        Workshop w=of(level).at(at);
        Pos p=pos(at);
        Cvt box=w.partsView().get(p).cvt();
        ratio(CURRENT,box.ratio()); ratio(TARGET,box.target());
        int speed=(int)Math.round(w.speed(p)*10000);
        data.set(INPUT,speed&32767); data.set(INPUT+1,speed>>15);
        var r=w.rating(p).orElse(null);
        data.set(LOAD,(int)Math.min(32767,Math.round(r==null ? 0 : 1000*r.loadFraction())));
        data.set(FLAGS,READY | (box.locked()?PROTECTED:0) | (w.locked(p)?CONFLICT:0)
                | (w.powered(p)?DRIVE:0) | (r!=null && r.governed()?GOVERNED:0));
    }
    @Override public boolean stillValid(Player p) {
        if (level==null) return true;
        if (p!=owner || p.level()!=level || !p.isCreative() || !level.hasChunkAt(at) || !level.mayInteract(p,at)
                || p.distanceToSqr(at.getX()+.5,at.getY()+.5,at.getZ()+.5)>64 || original==null
                || original.isRemoved() || level.getBlockEntity(at)!=original) return false;
        Workshop w=of(level).at(at); w.commit();
        Part part=w.partsView().get(pos(at));
        return part!=null && part.cvt()!=null;
    }
    @Override public void broadcastChanges() {
        if (level!=null && stillValid(owner)) update();
        super.broadcastChanges();
    }
    @Override public ItemStack quickMoveStack(Player p,int slot) { return ItemStack.EMPTY; }
}
