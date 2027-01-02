package principia.mechanics;

import principia.Principia;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import industry.core.Part;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import static principia.mechanics.MachineBlock.AXIS;
import static principia.mechanics.PulleyBlock.LINKS;

/** Each pulley owns just its positive span. The four sides of a moving strap
 * follow the two outer tangents and the wrap angles of the unequal drums. */
final class BeltRenderer {
    private static final RenderType STRAP=RenderType.entitySolid(ResourceLocation.fromNamespaceAndPath(
            Principia.ID,"textures/block/drive_strap.png"));
    private static final double PI=Math.PI, HALF_WIDTH=.16, THICK=.035;
    private final VertexConsumer vertices;
    private final PoseStack.Pose pose;
    private final int light,overlay;
    private double travel;
    private BeltRenderer(VertexConsumer vertices,PoseStack.Pose pose,int light,int overlay,double travel) {
        this.vertices=vertices; this.pose=pose; this.light=light; this.overlay=overlay; this.travel=travel;
    }
    static boolean outgoing(BlockState state) {
        return state.getBlock() instanceof PulleyBlock && (state.getValue(LINKS)&Part.POSITIVE)!=0;
    }
    static void render(Rotor rotor,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var state=rotor.getBlockState();
        if (!outgoing(state)) return;
        var axis=state.getValue(AXIS);
        var direction=DriveBelt.along(axis);
        var origin=rotor.getBlockPos();
        for (int d=1;d<=15;d++) {
            var q=origin.relative(direction,d);
            if (ChunkPos.asLong(q)!=ChunkPos.asLong(origin)) return;
            var end=rotor.getLevel().getBlockState(q);
            if (!end.hasProperty(AXIS) || end.getValue(AXIS)!=axis) return;
            if (end.is(ComponentType.DRIVE_BELT.block.get())) continue;
            if (!(end.getBlock() instanceof PulleyBlock wheel) || (end.getValue(LINKS)&Part.NEGATIVE)==0) return;
            double a=((PulleyBlock)state.getBlock()).part(state).radius(), b=wheel.part(end).radius();
            boolean z=axis==Direction.Axis.Z;
            pose.pushPose();
            pose.translate(.5,.5,.5);
            if (z) pose.mulPose(Axis.YP.rotationDegrees(90));
            double offset=(z ? 1 : -1)*rotor.phase(partial)*a;
            var belt=new BeltRenderer(buffers.getBuffer(STRAP),pose.last(),light,overlay,offset);
            double angle=Math.asin((a-b)/d);
            belt.section(0,a,angle,d,b,angle);
            belt.wrap(d,b,angle,PI-angle);
            belt.section(d,b,PI-angle,0,a,PI-angle);
            belt.wrap(0,a,PI-angle,2*PI+angle);
            pose.popPose();
            return;
        }
    }
    private void wrap(double center,double radius,double start,double end) {
        for (int i=0;i<12;i++) section(center,radius,start+(end-start)*i/12,
                center,radius,start+(end-start)*(i+1)/12);
    }
    private void section(double z0,double r0,double a0,double z1,double r1,double a1) {
        double c0=Math.cos(a0),s0=Math.sin(a0),c1=Math.cos(a1),s1=Math.sin(a1);
        double y0=r0*c0, y1=r1*c1;
        z0+=r0*s0; z1+=r1*s1;
        double next=travel+Math.hypot(y1-y0,z1-z0);
        double c=Math.cos((a0+a1)/2),s=Math.sin((a0+a1)/2);
        for (int side=-1;side<=1;side+=2) {
            double w=side*HALF_WIDTH, t=side>0 ? THICK : 0;
            vertex(w,y0+t*c0,z0+t*s0,0,travel,0,side*c,side*s);
            vertex(-w,y0+t*c0,z0+t*s0,1,travel,0,side*c,side*s);
            vertex(-w,y1+t*c1,z1+t*s1,1,next,0,side*c,side*s);
            vertex(w,y1+t*c1,z1+t*s1,0,next,0,side*c,side*s);
            // Reverse the winding on the far edge so both sides survive back-face culling.
            double inner=THICK-t;
            vertex(w,y0+inner*c0,z0+inner*s0,0,travel,side,0,0);
            vertex(w,y0+t*c0,z0+t*s0,.1,travel,side,0,0);
            vertex(w,y1+t*c1,z1+t*s1,.1,next,side,0,0);
            vertex(w,y1+inner*c1,z1+inner*s1,0,next,side,0,0);
        }
        travel=next;
    }
    private void vertex(double x,double y,double z,double u,double v,double nx,double ny,double nz) {
        // Each pulley circumference is a whole number of repeats, even when phase wraps.
        vertices.addVertex(pose,(float)x,(float)y,(float)z).setColor(-1).setUv((float)u,(float)(v*8/PI))
                .setOverlay(overlay).setLight(light).setNormal(pose,(float)nx,(float)ny,(float)nz);
    }
}
