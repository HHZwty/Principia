package principia;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

public final class Wrench extends Item {
    public interface Target {
        void inspect(ServerLevel level, UseOnContext context);
    }

    Wrench() { super(new Properties().stacksTo(1)); }

    public static void say(Player player, String format, Object... args) {
        player.displayClientMessage(Component.literal("§6[工业原理] §f" + String.format(Locale.ROOT,format,args)),false);
    }

    @Override public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        var state = ctx.getLevel().getBlockState(ctx.getClickedPos());
        if (player == null || !(state.getBlock() instanceof Target target)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (player.isCreative()) target.inspect(level, ctx);
        else say(player,"试玩工具仅供创造模式使用。");
        return InteractionResult.CONSUME;
    }
}
