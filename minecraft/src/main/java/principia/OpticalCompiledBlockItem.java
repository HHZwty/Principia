package principia;

import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.InterfacePort;
import industry.optics.assembly.InterfaceTransfer;
import industry.optics.assembly.OpticalConstruction;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/** 已编译构件的物品形态：方块放置时由 setPlacedBy 把构造和快照交给 BE。 */
final class OpticalCompiledBlockItem extends BlockItem {
    OpticalCompiledBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        OpticalCompiledData.Stored stored = OpticalCompiledData.readItem(stack);
        if (stored == null) {
            lines.add(Component.literal("缺少编译数据（不能复原光路）").withStyle(net.minecraft.ChatFormatting.RED));
            return;
        }
        if (stored.construction() != null) {
            OpticalConstruction construction = stored.construction();
            lines.add(Component.literal("构造: " + OpticalAssemblyText.blankName(construction.blankId())
                    + " · " + construction.modules().size() + " 件小原件"));
            for (OpticalConstruction.PlacedModule module : construction.modules()) {
                lines.add(Component.literal("  " + OpticalAssemblyText.modifierName(module.modifierId())
                        + " @" + module.x() + "," + module.y()).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            for (OpticalConstruction.PortBinding binding : construction.bindings()) {
                lines.add(Component.literal("  绑定 " + OpticalAssemblyText.bindingText(binding))
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        }
        CompiledOpticalPart compiled = stored.compiled();
        if (compiled != null) {
            for (InterfacePort port : compiled.interfaces()) {
                lines.add(Component.literal("接口 " + OpticalAssemblyText.portText(port))
                        .withStyle(net.minecraft.ChatFormatting.AQUA));
            }
            for (InterfaceTransfer transfer : compiled.transfers()) {
                lines.add(Component.literal("转换 " + OpticalAssemblyText.transferText(transfer))
                        .withStyle(net.minecraft.ChatFormatting.AQUA));
            }
            lines.add(Component.literal(OpticalAssemblyText.propertyLine(compiled.part()))
                    .withStyle(net.minecraft.ChatFormatting.AQUA));
            if (compiled.dynamic()) {
                lines.add(Component.literal("含周期描述符 · 稳态按平均响应"));
            }
            lines.add(Component.literal("编译版本 v" + compiled.compilerVersion())
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        } else {
            lines.add(Component.literal("仅有构造记录 · 放置时按当前目录重编译")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW));
        }
    }
}
