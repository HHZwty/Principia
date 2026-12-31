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
        var axis=state.getValue(MachineBlock.AXIS);
        // Pack each normal independently; signed low byte is the original horizontal display.
        int packed=rotor.indicator;
        int y=(byte)packed;
        packed-=y;
        if (y!=0) stock(y,net.minecraft.core.Direction.Axis.Y,axis,rotor,pose,buffers,overlay);
        if ((byte)(packed>>8)!=0) stock((byte)(packed>>8),net.minecraft.core.Direction.Axis.X,axis,rotor,pose,buffers,overlay);
        if ((byte)(packed>>16)!=0) stock((byte)(packed>>16),net.minecraft.core.Direction.Axis.Z,axis,rotor,pose,buffers,overlay);
    }
    private void stock(int code,net.minecraft.core.Direction.Axis normal,net.minecraft.core.Direction.Axis axis,
                       Rotor rotor,PoseStack pose,MultiBufferSource buffers,int overlay) {
        var n=net.minecraft.world.phys.Vec3.atLowerCornerOf(net.minecraft.core.Direction.fromAxisAndDirection(normal,net.minecraft.core.Direction.AxisDirection.POSITIVE).getNormal());
        var a=net.minecraft.world.phys.Vec3.atLowerCornerOf(net.minecraft.core.Direction.fromAxisAndDirection(axis,net.minecraft.core.Direction.AxisDirection.POSITIVE).getNormal());
        var point=n.scale(.5).add(a.cross(n).scale(code<0 ? -.88 : .88));
        var icon = switch (Math.abs(code)) {
            case 2 -> Principia.WORKPIECE.get();
            case 3 -> Principia.CUT10.get();
            case 4 -> Principia.CUT20.get();
            case 10 -> Principia.THIN.get();
            case 20 -> Principia.PLATE.get();
            default -> Principia.BILLET.get();
        };
        pose.pushPose();
        pose.translate(.5+point.x,.5+point.y,.5+point.z);
        pose.mulPose(entities.cameraOrientation());
        pose.scale(.68f,.68f,.68f);
        items.renderStatic(new ItemStack(icon),ItemDisplayContext.NONE,0xf000f0,overlay,pose,buffers,rotor.getLevel(),0);
        pose.popPose();
    }
}
