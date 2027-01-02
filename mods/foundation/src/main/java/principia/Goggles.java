package principia;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredItem;

public final class Goggles extends Item implements Equipable {
    public enum Module {
        IDENTITY("identification_module","基础识别","零件、轴向与规格",0xff93dfff),
        MOTION("kinematics_module","运动学","转速、线速度与旋向",0xff60e4c6),
        DRIVE("dynamics_module","动力学","整链负载、功率与动能",0xffffc373),
        PATH("structure_module","结构分析","辊缝、出料与故障定位",0xffc7adff),
        OPTICAL("optical_module","光学显示","输入、输出与光学性质",0xff8de6ff);
        final String id, name, description;
        public final int color;
        DeferredItem<Item> item;
        Module(String id,String name,String description,int color) {
            this.id=id; this.name=name; this.description=description; this.color=color;
        }
        int bit() { return 1<<ordinal(); }
        public boolean in(int mask) { return (bit()&mask)!=0; }
    }
    static final Module[] MODULES=Module.values();
    Goggles() { super(new Properties().stacksTo(1)); }
    @Override public EquipmentSlot getEquipmentSlot() { return EquipmentSlot.HEAD; }
    static ItemContainerContents contents(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY);
    }
    static int mask(ItemStack stack) {
        if (!(stack.getItem() instanceof Goggles)) return 0;
        int mask=0;
        var c=contents(stack);
        for (int i=0;i<Math.min(MODULES.length,c.getSlots());i++) {
            if (c.getStackInSlot(i).is(MODULES[i].item.get())) mask|=MODULES[i].bit();
        }
        return mask;
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        ItemStack held=player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) player.openMenu(new SimpleMenuProvider(
                    (id,inv,p)->new GoggleMenu(id,inv,hand),held.getHoverName()));
            return InteractionResultHolder.sidedSuccess(held,level.isClientSide());
        }
        // Vanilla creative equip copies stacks. Move the actual goggles and installed parts instead.
        if (!player.getItemBySlot(EquipmentSlot.HEAD).isEmpty() || !player.canUseSlot(EquipmentSlot.HEAD)) {
            if (!level.isClientSide()) Wrench.say(player,"请先腾出头盔栏。潜行右键可装卸模块。");
            return InteractionResultHolder.fail(held);
        }
        player.setItemSlot(EquipmentSlot.HEAD,held.copy());
        return InteractionResultHolder.sidedSuccess(ItemStack.EMPTY,level.isClientSide());
    }
    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        int mask=mask(stack);
        lines.add(Component.literal("潜行右键装卸模块  ·  右键佩戴").withStyle(ChatFormatting.AQUA));
        if (mask==0) lines.add(Component.literal("尚未安装模块").withStyle(ChatFormatting.GOLD));
        for (var m:MODULES) if (m.in(mask)) lines.add(Component.literal("+ "+m.name).withColor(m.color));
    }
}
