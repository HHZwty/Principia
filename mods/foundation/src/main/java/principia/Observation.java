package principia;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One bounded, read-only snapshot for one observer. No client-supplied positions. */
public record Observation(ResourceLocation dimension, BlockPos target, int mask, List<Row> rows,
                   Direction rotation, Path path) implements CustomPacketPayload {
    public record Row(int color,String text,String brief,int priority) {
        public Row(int color,String text) { this(color,text,text,color==ALERT?5:1); }
    }
    public record Path(BlockPos anchor,Direction normal,Direction feed,BlockPos inlet,BlockPos outlet,boolean blocked,BlockPos support) {}
    public static final int ALERT=0xffff9077;
    private static final Type<Observation> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(Principia.ID,"observation"));
    static final StreamCodec<FriendlyByteBuf,Observation> CODEC=StreamCodec.of((b,o)->{
        b.writeResourceLocation(o.dimension); b.writeBlockPos(o.target); b.writeByte(o.mask);
        b.writeCollection(o.rows,(buf,r)->{ buf.writeInt(r.color); buf.writeUtf(r.text,128); buf.writeBoolean(!r.brief.equals(r.text));
            if (!r.brief.equals(r.text)) buf.writeUtf(r.brief,96); buf.writeByte(r.priority); });
        b.writeNullable(o.rotation,FriendlyByteBuf::writeEnum);
        b.writeNullable(o.path,(buf,p)->{
            buf.writeBlockPos(p.anchor); buf.writeEnum(p.normal);
            buf.writeNullable(p.feed,FriendlyByteBuf::writeEnum); buf.writeBlockPos(p.inlet); buf.writeBlockPos(p.outlet); buf.writeBoolean(p.blocked);
            buf.writeNullable(p.support,(out,pos)->out.writeBlockPos(pos));
        });
    },b->new Observation(b.readResourceLocation(),b.readBlockPos(),b.readUnsignedByte(),
        b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,24),buf->{
            int color=buf.readInt(); String text=buf.readUtf(128);
            return new Row(color,text,buf.readBoolean()?buf.readUtf(96):text,buf.readUnsignedByte());
        }),
        b.readNullable(buf->buf.readEnum(Direction.class)),
        b.readNullable(buf->new Path(buf.readBlockPos(),buf.readEnum(Direction.class),
            buf.readNullable(in->in.readEnum(Direction.class)),buf.readBlockPos(),buf.readBlockPos(),buf.readBoolean(),buf.readNullable(in->in.readBlockPos())))));
    @Override public Type<Observation> type() { return TYPE; }

    // Client main thread only. Never retain a disconnected player or load client classes on the server.
    private static WeakReference<Player> viewer=new WeakReference<>(null);
    private static Observation latest;
    private static int received;
    private static net.minecraft.world.item.component.ItemContainerContents knownContents;
    private static int knownMask;
    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(TYPE,CODEC,(o,ctx)->{
            viewer=new WeakReference<>(ctx.player()); received=ctx.player().tickCount; latest=o;
        });
    }
    static Observation current(Player p,BlockPos at) {
        if (latest==null || viewer.get()!=p || p.tickCount-received>8 || !latest.target.equals(at)
                || !p.level().dimension().location().equals(latest.dimension)) return null;
        int meter=held(p);
        if (meter!=0) return latest.mask==meter ? latest : null;
        var helmet=p.getItemBySlot(EquipmentSlot.HEAD);
        if (!helmet.is(Principia.GOGGLES.get())) return null;
        // Components are immutable. Re-read the module stacks only on an actual change.
        var contents=Goggles.contents(helmet);
        if (contents!=knownContents) { knownContents=contents; knownMask=Goggles.mask(helmet); }
        return knownMask==latest.mask ? latest : null;
    }
    public static final int PERIOD=4;
    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || (p.tickCount+p.getId())%PERIOD!=0
                || !p.isAlive() || p.isSpectator()) return;
        int mask=held(p);
        if (mask==0) mask=Goggles.mask(p.getItemBySlot(EquipmentSlot.HEAD));
        if (mask==0 || !(p.pick(Math.min(6,p.blockInteractionRange()),1,false) instanceof BlockHitResult hit)
                || hit.getType()!=HitResult.Type.BLOCK) return;
        var snapshot=sample(p.serverLevel(),hit,mask);
        if (snapshot!=null) PacketDistributor.sendToPlayer(p,snapshot);
    }
    public interface Instrument { int mask(); }
    public interface Target {
        Observation observe(ServerLevel level, BlockHitResult hit, int mask);
        default boolean largeOverlay() { return false; }
    }
    private static int held(Player player) {
        return player.getMainHandItem().getItem() instanceof Instrument instrument ? instrument.mask() : 0;
    }
    static Observation sample(ServerLevel level,BlockHitResult hit,int mask) {
        BlockPos at=hit.getBlockPos();
        if (mask==0 || !level.hasChunkAt(at)) return null;
        return level.getBlockState(at).getBlock() instanceof Target target ? target.observe(level, hit, mask) : null;
    }
}
