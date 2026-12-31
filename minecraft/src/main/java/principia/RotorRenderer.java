package principia;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid=Principia.ID, value=Dist.CLIENT)
public final class RotorRenderer implements BlockEntityRenderer<Rotor> {
    private final ItemRenderer items;
    private final EntityRenderDispatcher entities;
    private final java.util.Map<net.minecraft.world.level.block.Block, ItemStack> models = new java.util.HashMap<>();
    private RotorRenderer(ItemRenderer items, EntityRenderDispatcher entities) { this.items = items; this.entities = entities; }
    @Override public AABB getRenderBoundingBox(Rotor rotor) { return new AABB(rotor.getBlockPos()).inflate(1); }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Principia.ROTOR.get(), ctx -> new RotorRenderer(ctx.getItemRenderer(),ctx.getEntityRenderer()));
    }
    @Override public void render(Rotor rotor, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = rotor.getBlockState();
        if (!(state.getBlock() instanceof MachineBlock b) || !b.type.moving()) return;
        pose.pushPose();
        pose.translate(.5,.5,.5);
        switch (state.getValue(MachineBlock.AXIS)) {
            case X -> pose.mulPose(Axis.ZP.rotationDegrees(-90));
            case Z -> pose.mulPose(Axis.XP.rotationDegrees(90));
            case Y -> { }
        }
        pose.mulPose(Axis.YP.rotation((float)rotor.phase(partial)));
        items.renderStatic(models.computeIfAbsent(b,ItemStack::new), ItemDisplayContext.NONE, light, overlay,pose,buffers,rotor.getLevel(),0);
        pose.popPose();
        if (rotor.indicator == 0) return;
        var icon = switch (Math.abs(rotor.indicator)) {
            case 2 -> Principia.WORKPIECE.get();
            case 3 -> Principia.CUT10.get();
            case 4 -> Principia.CUT20.get();
            case 10 -> Principia.THIN.get();
            case 20 -> Principia.PLATE.get();
            default -> Principia.BILLET.get();
        };
        pose.pushPose();
        double side = rotor.indicator < 0 ? -.88 : .88;
        if (state.getValue(MachineBlock.AXIS) == net.minecraft.core.Direction.Axis.X) pose.translate(.5,1,.5+side);
        else pose.translate(.5-side,1,.5);
        pose.mulPose(entities.cameraOrientation());
        pose.scale(.68f,.68f,.68f);
        items.renderStatic(new ItemStack(icon),ItemDisplayContext.NONE,0xf000f0,overlay,pose,buffers,rotor.getLevel(),0);
        pose.popPose();
    }
}
