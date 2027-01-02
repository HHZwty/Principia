package principia.optics;

import principia.Wrench;
import industry.optics.Facing;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;

/** 测试用快捷工具：点击光学方块的某个出射面，切换该连接上的观察断点。 */
final class OpticalBreakTool extends Item {
    OpticalBreakTool() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<net.minecraft.network.chat.Component> lines,
                                TooltipFlag flag) {
        lines.add(net.minecraft.network.chat.Component.literal("对光学方块的光束出射面右键").withStyle(net.minecraft.ChatFormatting.AQUA));
        lines.add(net.minecraft.network.chat.Component.literal("只切分面板显示，不阻断光路；再次点击取消"));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (!player.isCreative()) {
            Wrench.say(player, "试玩工具仅供创造模式使用。");
            return InteractionResult.CONSUME;
        }
        BlockPos p = ctx.getClickedPos();
        BlockState state = level.getBlockState(p);
        if (!(state.getBlock() instanceof OpticalBlock)) {
            Wrench.say(player, "请对着光学方块的光束出射面右键。");
            return InteractionResult.CONSUME;
        }
        Facing face = OpticalComponent.facing(ctx.getClickedFace());
        int result = OpticalData.toggleBreakpoint(level, p, face);
        if (result == 0) {
            Wrench.say(player, "该面没有有效的出射连接，无法设置断点。请换到光束离开方块的那一面。");
        } else if (result == 1) {
            Wrench.say(player, "光路断点已设置：%s · %s。空手右键可查看当前分段。", p.toShortString(), face);
        } else {
            Wrench.say(player, "光路断点已取消。");
        }
        return InteractionResult.CONSUME;
    }
}
