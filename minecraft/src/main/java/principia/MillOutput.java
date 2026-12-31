package principia;

import industry.core.Lane;
import industry.core.Nip;
import industry.core.Workshop;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import static principia.FactoryData.*;

/** Only the server owns material. Never acknowledge an output until its destination accepts it. */
final class MillOutput {
    private MillOutput() {}

    // Each supported Minecraft workpiece is one whole item of its actual size. Never round
    // a custom plate (e.g. 19.9 mm) to a nearby catalogue grade.
    static boolean clear(ServerLevel level, BlockPos p) {
        return level.isInWorldBounds(p) && level.hasChunkAt(p) && level.isEmptyBlock(p);
    }
    private static BlockPos dropPosition(ServerLevel level, Workshop w, Workshop.Output out) {
        BlockPos p = block(out.location().pos());
        if (clear(level,p)) return p;
        // A finished plate waits at the actual outlet. A dismantled mill may no longer have one.
        if (out.reason() == Workshop.Reason.EXIT) {
            for (Nip nip : w.nips()) {
                if (of(level).control(nip).exit(nip).equals(out.location())) return null;
            }
        }
        for (Direction d : Direction.values()) if (clear(level,p.relative(d))) return p.relative(d);
        if (clear(level,p.above(2))) return p.above(2);
        return null;
    }
    static void eject(ServerLevel level, Workshop w) {
        for (var out : w.pendingOutputs()) {
            BlockPos p = dropPosition(level,w,out);
            if (p == null) continue;
            ItemStack stack=Steel.stack(out.piece());
            if (stack.isEmpty()) continue;
            ItemEntity entity = new ItemEntity(level,p.getX()+.5,p.getY()+.55,p.getZ()+.5,stack);
            entity.setDeltaMovement(0,.09,0);
            entity.setDefaultPickUpDelay();
            if (!level.addFreshEntity(entity)) continue;
            if (w.reclaim(out).isEmpty()) { entity.discard(); continue; }
            if (out.reason() == Workshop.Reason.EXIT)
                level.playSound(null,p,SoundEvents.ANVIL_USE,SoundSource.BLOCKS,.25f,1.45f);
        }
    }

    static boolean take(ServerLevel level, Workshop w, Nip nip, Player player) {
        return take(level,w,Lane.of(nip),nip,player);
    }
    static boolean take(ServerLevel level, Workshop w, Lane lane, Nip nip, Player player) {
        if (w.reserved(lane)) {
            MillTool.say(player,"同一张带材，请在上游轧机 %s 取回。",block(w.strip(lane).orElseThrow().owner().pos()).toShortString());
            return false;
        }
        var piece = w.read(lane).orElseThrow().piece();
        var out = nip==null ? null : of(level).control(nip).pending(w,nip);
        if (piece.isEmpty() && out == null) { MillTool.say(player,"工位是空的，成品会从出口自动掉出。"); return false; }
        ItemStack one=Steel.stack(piece.isPresent() ? piece.get() : out.piece());
        if (one.isEmpty()) { MillTool.say(player,"无法识别工件，已保留原件。"); return false; }
        var inv = player.getInventory();
        int slot = inv.getSlotWithRemainingSpace(one);
        if (slot < 0) slot = inv.getFreeSlot();
        if (slot < 0) { MillTool.say(player,"背包已满，工件仍在机器里。请先腾出一格。"); return false; }
        if (piece.isPresent() ? w.extract(lane).isEmpty() : w.reclaim(out).isEmpty()) return false;
        if (inv.getItem(slot).isEmpty()) inv.setItem(slot,one);
        else inv.getItem(slot).grow(1);
        inv.setChanged();
        // A manual recovery must leave the nip empty for adjustment, even with a live hopper.
        MillControl c=nip==null ? null : of(level).control(nip);
        boolean paused=c!=null && c.auto;
        if (paused) c.auto=false;
        if (nip==null && w.partsView().get(lane.pos()).kind()!=industry.core.Kind.BELT) {
            paused=of(level).automatic(lane.pos());
            if (paused) of(level).automatic(lane.pos(),false);
        }
        of(level).setDirty();
        var message=net.minecraft.network.chat.Component.literal("已取回 ").append(one.getHoverName());
        if (paused) message.append(" · 已关闭自动送料");
        player.displayClientMessage(message,true);
        return true;
    }
}
