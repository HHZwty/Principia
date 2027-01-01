package principia;

import industry.optics.OpticalPart;
import industry.optics.assembly.EdgeSocket;
import industry.optics.assembly.InterfacePort;
import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalBlank;
import industry.optics.assembly.OpticalModifier;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** 创造模式目录物品：粗胚和小原件只用于装配台选材，不直接参与光路。 */
final class OpticalCatalogItem extends Item {
    enum Category { BLANK, MODIFIER }

    private final Category category;
    private final String catalogId;

    OpticalCatalogItem(Category category, String catalogId) {
        super(new Properties());
        this.category = category;
        this.catalogId = catalogId;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        if (category == Category.BLANK) {
            OpticalBlank blank = OpticalAssemblies.blank(catalogId);
            lines.add(Component.literal("机械加工粗胚 · 槽位网格 " + blank.gridWidth() + "×" + blank.gridHeight()));
            if (!blank.basePorts().isEmpty()) {
                StringBuilder ports = new StringBuilder("固定接口: ");
                for (int i = 0; i < blank.basePorts().size(); i++) {
                    if (i > 0) ports.append("; ");
                    ports.append(OpticalAssemblyText.portText(blank.basePorts().get(i)));
                }
                lines.add(Component.literal(ports.toString()).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            if (!blank.edgeSockets().isEmpty()) {
                StringBuilder sockets = new StringBuilder("边缘插槽: ");
                for (int i = 0; i < blank.edgeSockets().size(); i++) {
                    if (i > 0) sockets.append("; ");
                    sockets.append(OpticalAssemblyText.edgeSocketText(blank.edgeSockets().get(i)));
                }
                lines.add(Component.literal(sockets.toString()).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            lines.add(Component.literal("在光学装配台中选择并安装小原件").withStyle(net.minecraft.ChatFormatting.AQUA));
        } else {
            OpticalModifier modifier = OpticalAssemblies.modifier(catalogId);
            lines.add(Component.literal(String.format(Locale.ROOT, "小原件 · 占地 %d×%d", modifier.width(), modifier.height())));
            StringBuilder allowed = new StringBuilder();
            for (OpticalPart.Kind kind : modifier.allowedKinds()) {
                if (allowed.length() > 0) allowed.append('/');
                allowed.append(OpticalData.kindName(kind));
            }
            lines.add(Component.literal("适用: " + allowed).withStyle(net.minecraft.ChatFormatting.GRAY));
            for (String interfaceLine : OpticalAssemblyText.modifierInterfaceLines(modifier)) {
                lines.add(Component.literal(interfaceLine).withStyle(net.minecraft.ChatFormatting.AQUA));
            }
        }
    }
}
