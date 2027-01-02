package principia.mechanics;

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

@EventBusSubscriber(modid=Mechanics.MOD_ID, value=Dist.CLIENT)
public final class RotorRenderer implements BlockEntityRenderer<Rotor> {
    private final ItemRenderer items;
    private final EntityRenderDispatcher entities;
    private final java.util.Map<net.minecraft.world.level.block.Block, ItemStack> models = new java.util.HashMap<>();
    private RotorRenderer(ItemRenderer items, EntityRenderDispatcher entities) { this.items = items; this.entities = entities; }
    @Override public AABB getRenderBoundingBox(Rotor rotor) {
        var bounds=new AABB(rotor.getBlockPos()).inflate(1);
        var state=rotor.getBlockState();
        if (!BeltRenderer.outgoing(state)) return bounds;
        return state.getValue(MachineBlock.AXIS)==net.minecraft.core.Direction.Axis.X
                ? bounds.expandTowards(0,0,15) : bounds.expandTowards(15,0,0);
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Mechanics.ROTOR.get(), ctx -> new RotorRenderer(ctx.getItemRenderer(),ctx.getEntityRenderer()));
    }
    @Override public void render(Rotor rotor, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = rotor.getBlockState();
        if (!(state.getBlock() instanceof MachineBlock b) || !b.type.moving()) return;
        if (b.type.horizontalFeed() && b.type!=ComponentType.SHEAR_FEED) {
            belt(rotor,partial,pose,buffers,light,overlay,b);
            return;
        }
        pose.pushPose();
        pose.translate(.5,.5,.5);
        switch (state.getValue(MachineBlock.AXIS)) {
            case X -> pose.mulPose(Axis.ZP.rotationDegrees(-90));
            case Z -> pose.mulPose(Axis.XP.rotationDegrees(90));
            case Y -> { }
        }
        if (b.type==ComponentType.KNIFE_ROTOR && state.getValue(MachineBlock.AXIS)==net.minecraft.core.Direction.Axis.Z)
            pose.mulPose(Axis.YP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotation((float)rotor.phase(partial)));
        items.renderStatic(models.computeIfAbsent(b,ItemStack::new), ItemDisplayContext.NONE, light, overlay,pose,buffers,rotor.getLevel(),0);
        pose.popPose();
        if (b.type.pulley()) {
            BeltRenderer.render(rotor,partial,pose,buffers,light,overlay);
            return;
        }
        if (rotor.indicator == 0) return;
        var axis=state.getValue(MachineBlock.AXIS);
        if (b.type==ComponentType.SHEAR_FEED) {
            int code=Math.abs(rotor.indicator);
            double travel=Math.signum(rotor.indicator)*((code/32)/8.0-.5)*1.5;
            boolean z=axis==net.minecraft.core.Direction.Axis.Z;
            pose.pushPose();
            pose.translate(.5+(z?travel:0),1,.5+(z?0:travel));
            icon(code%32,rotor,pose,buffers,overlay);
            pose.popPose();
            return;
        }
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
        pose.pushPose();
        pose.translate(.5+point.x,.5+point.y,.5+point.z);
        icon(Math.abs(code),rotor,pose,buffers,overlay);
        pose.popPose();
    }
    private void belt(Rotor rotor,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay,MachineBlock b) {
        pose.pushPose();
        pose.translate(.5,.5,.5);
        boolean z=rotor.getBlockState().getValue(MachineBlock.AXIS)==net.minecraft.core.Direction.Axis.Z;
        if (z) pose.mulPose(Axis.YP.rotationDegrees(-90));
        items.renderStatic(models.computeIfAbsent(b,ItemStack::new),ItemDisplayContext.NONE,light,overlay,pose,buffers,rotor.getLevel(),0);
        var shaft=models.computeIfAbsent(ComponentType.SHAFT.block.get(),ItemStack::new);
        for (int end=-1;end<=1;end+=2) {
            pose.pushPose();
            pose.translate(0,b.type==ComponentType.BELT?.035:-.19,end*.31);
            pose.mulPose(Axis.ZP.rotationDegrees(-90));
            pose.mulPose(Axis.YP.rotation((float)rotor.phase(partial)));
            pose.scale(1.1f,1.025f,1.1f);
            items.renderStatic(shaft,ItemDisplayContext.NONE,light,overlay,pose,buffers,rotor.getLevel(),0);
            pose.popPose();
        }
        pose.popPose();
        if (rotor.indicator==0) return;
        int value=Math.abs(rotor.indicator);
        double travel=Math.signum(rotor.indicator)*((value/32)/8.0-.5)*.82;
        pose.pushPose();
        pose.translate(.5+(z?travel:0),1.18,.5+(z?0:travel));
        icon(value%32,rotor,pose,buffers,overlay);
        pose.popPose();
    }
    private void icon(int code,Rotor rotor,PoseStack pose,MultiBufferSource buffers,int overlay) {
        var icon = switch (code) {
            case 2 -> Mechanics.WORKPIECE.get();
            case 3 -> Mechanics.CUT10.get();
            case 4 -> Mechanics.CUT20.get();
            case 10 -> Mechanics.THIN.get();
            case 20 -> Mechanics.PLATE.get();
            default -> Mechanics.BILLET.get();
        };
        pose.mulPose(entities.cameraOrientation());
        pose.scale(.68f,.68f,.68f);
        items.renderStatic(new ItemStack(icon),ItemDisplayContext.NONE,0xf000f0,overlay,pose,buffers,rotor.getLevel(),0);
    }
}
