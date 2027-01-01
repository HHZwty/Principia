package principia;

import industry.core.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import static principia.FactoryData.*;

/** Shared single-piece input and display for conveyors and independently driven shears. */
final class Conveyor {
    private Conveyor() {}
    static Lane lane(Workshop w,Pos p) {
        return new Lane(p,w.partsView().get(p).axis()==Axis.X ? Axis.Z : Axis.X);
    }
    static int sign(Workshop w,Lane lane) {
        int k=lane.axis()==Axis.Z ? 1 : -1;
        int actual=(int)Math.signum(w.speed(lane.pos()));
        return k*(actual==0 ? w.commandedSign(lane.pos()) : actual);
    }
    static boolean accept(Workshop w,Lane lane,ItemStack stack,boolean simulate) {
        Steel steel=Steel.read(stack);
        int dir=sign(w,lane);
        int stop=w.cutLengthMm(lane);
        if (w.partsView().get(lane.pos()).kind()==Kind.SHEAR_FEED) {
            if (steel==null || steel.gauge()>Steel.MAX || w.rotaryShear(lane).pitchMm()==0) return false;
        }
        return steel!=null && w.holdCause(lane.pos())==null && (stop==0 || PlateShear.accepts(steel.piece(),stop)) && dir!=0 && w.powered(lane.pos()) && !w.reserved(lane) && w.batchDirection(lane)==0
                && (simulate || w.feed(lane,dir,steel.piece()));
    }
    static String rotaryStatus(Workshop w,Lane lane) {
        var r=w.rotaryShear(lane);
        if (!r.assembled()) return "检查上刀轴、轴向和四端支撑";
        if (!r.powered()) return "检查双轴动力和齿轮配对";
        if (r.pitchMm()==0) return "检查旋向、停机或堵转";
        return String.format(java.util.Locale.ROOT,"瞬时 %.1f mm/刀",r.pitchMm());
    }
    static void use(ServerLevel level,Workshop w,Pos p,Player player,ItemStack held) {
        Lane lane=lane(w,p);
        if (held.isEmpty() || player.isShiftKeyDown()) {
            MillOutput.take(level,w,lane,null,player);
            return;
        }
        if (w.holdCause(p)!=null) MillTool.say(player,ChunkSafety.reason(level,w.holdCause(p)));
        else if (!feed(level,w,lane,player,held)) MillTool.say(player,"请检查带轮动力和带上工件。空手右键取料。");
    }
    static boolean feed(ServerLevel level,Workshop w,Lane lane,Player player,ItemStack held) {
        var inv=player.getInventory();
        for(int slot=0;slot<inv.getContainerSize();slot++) if (inv.getItem(slot)==held) {
            if (!accept(w,lane,held,false)) return false;
            inv.setItem(slot,held.copyWithCount(held.getCount()-1));
            inv.setChanged(); of(level).setDirty();
            return true;
        }
        return false;
    }
    // Scan only the head of a powered run, never every belt in the factory.
    static void scan(ServerLevel level,Workshop w,Pos p) {
        if (w.holdCause(p)!=null || !w.powered(p)) return;
        Lane lane=lane(w,p);
        int dir=sign(w,lane);
        if (dir==0 || w.batchDirection(lane)!=0 || w.receiver(lane,-dir)!=null) return;
        Kind kind=w.partsView().get(p).kind();
        if (kind==Kind.SHEAR_FEED && w.rotaryShear(lane).pitchMm()==0) return;
        // The knife occupies the top of a rotary shear. Keep the legacy top pickup, too.
        if (kind!=Kind.BELT && pickup(level,w,lane,block(w.port(lane,-dir).pos()))) return;
        if (kind!=Kind.SHEAR_FEED) pickup(level,w,lane,block(p).above());
    }
    private static boolean pickup(ServerLevel level,Workshop w,Lane lane,BlockPos inlet) {
        if (!MillOutput.clear(level,inlet)) return false;
        for (ItemEntity e:level.getEntitiesOfClass(ItemEntity.class,new AABB(inlet),ItemEntity::isAlive)) {
            if (e.hasPickUpDelay() || !e.blockPosition().equals(inlet) || !accept(w,lane,e.getItem(),false)) continue;
            int count=e.getItem().getCount();
            if (count==1) e.discard(); else e.setItem(e.getItem().copyWithCount(count-1));
            return true;
        }
        return false;
    }
    static int icon(Workshop w,Pos p) {
        Lane lane=lane(w,p);
        int dir=w.batchDirection(lane);
        if (w.reserved(lane)) {
            var strip=w.strip(lane).orElseThrow();
            Steel steel=Steel.from(strip.section());
            return w.batchDirection(strip.owner())*((steel==null ? 2 : steel.indicator())+32*4);
        }
        if (dir==0) return 0;
        var reading=w.read(lane).orElseThrow();
        Steel steel=Steel.from(reading.piece().orElseThrow());
        // Eight visible steps; no separate motion packets per item.
        return dir*((steel==null?2:steel.indicator())+32*(int)(reading.progress()*8));
    }
}
