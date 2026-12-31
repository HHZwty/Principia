package principia;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid=Principia.ID,value=Dist.CLIENT)
public final class GoggleOverlay {
    private static final int FLOW=0xffbca6ff, BAD=0xffff7660, MOTION=0xff62ffde;
    private static Observation visible(Minecraft mc) {
        if (mc.player==null || mc.level==null || mc.screen!=null || mc.options.hideGui || !mc.options.getCameraType().isFirstPerson()
                || mc.getCameraEntity()!=mc.player || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return null;
        return Observation.current(mc.player,hit.getBlockPos());
    }
    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        Minecraft mc=Minecraft.getInstance();
        var o=visible(mc);
        if (o==null || o.rows().isEmpty()) return;
        var g=event.getGuiGraphics();
        int width=164;
        for (var row:o.rows()) width=Math.max(width,mc.font.width(row.text())+18);
        int height=24+o.rows().size()*12;
        float scale=Math.min(1f,Math.min((g.guiWidth()*.48f-8)/width,(float)(g.guiHeight()-36)/height));
        g.pose().pushPose();
        g.pose().translate(g.guiWidth()-8-width*scale,8,0);
        g.pose().scale(scale,scale,1);
        g.fill(0,0,width,height,0xd0101c25);
        g.fill(0,0,width,16,0xea24414a);
        g.fill(0,16,width,17,0xffdba65f);
        g.drawString(mc.font,"PRINCIPIA  /  工程观测",7,4,0xffecf7f6,false);
        int y=21;
        for (var row:o.rows()) {
            g.fill(3,y,5,y+9,row.color());
            g.drawString(mc.font,row.text(),10,y,row.color(),false);
            y+=12;
        }
        g.pose().popPose();
    }
    @SubscribeEvent public static void world(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var o=visible(mc);
        if (o==null || (o.rotation()==null && o.path()==null)) return;
        var pose=event.getPoseStack();
        var eye=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();
        var lines=buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        // Subtract in doubles before sending local float vertices, also near the world border.
        var origin=Vec3.atLowerCornerOf(o.target());
        pose.translate(origin.x-eye.x,origin.y-eye.y,origin.z-eye.z);
        if (o.rotation()!=null) {
            boolean large=mc.level.getBlockState(o.target()).is(ComponentType.GEAR_60.block.get());
            arc(pose,lines,new Vec3(.5,.5,.5),o.rotation(),large ? .87 : .63,eye.subtract(origin));
        }
        var path=o.path();
        if (path!=null) {
            if (path.support()!=null) box(pose,lines,path.support().subtract(o.target()),BAD);
            if (path.feed()!=null) {
                var normal=unit(path.normal());
                var center=Vec3.atCenterOf(path.anchor().subtract(o.target())).add(normal.scale(.5));
                var feed=unit(path.feed());
                int color=path.blocked()?BAD:FLOW;
                var inlet=path.anchor().relative(path.feed().getOpposite()).subtract(o.target());
                box(pose,lines,inlet,0xff72caff);
                var tip=center.add(feed.scale(1.37));
                line(pose,lines,center.subtract(feed.scale(1.37)),tip,color);
                head(pose,lines,tip,feed,normal,color);
                head(pose,lines,center.subtract(feed.scale(.72)),feed,normal,color);
                box(pose,lines,path.anchor().relative(path.feed()).subtract(o.target()),color);
            }
        }
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
    private static Vec3 unit(Direction d) { return Vec3.atLowerCornerOf(d.getNormal()); }
    private static void box(PoseStack pose,VertexConsumer lines,BlockPos p,int color) {
        LevelRenderer.renderLineBox(pose,lines,new AABB(p).inflate(.012),
                ((color>>16)&255)/255f,((color>>8)&255)/255f,(color&255)/255f,1f);
    }
    private static void arc(PoseStack pose,VertexConsumer lines,Vec3 center,Direction rotation,double radius,Vec3 eye) {
        var axis=unit(rotation);
        // End the arc on the visible side even when looking across the shaft rather than along it.
        var offset=eye.subtract(center);
        var radial=offset.subtract(axis.scale(offset.dot(axis)));
        var u=radial.lengthSqr()<.001 ? (rotation.getAxis()==Direction.Axis.Y ? unit(Direction.EAST) : unit(Direction.UP)) : radial.normalize();
        var v=axis.cross(u);
        Vec3 prev=null;
        for (int i=-20;i<=0;i++) {
            double a=i*Math.PI/16;
            var point=center.add(u.scale(radius*Math.cos(a))).add(v.scale(radius*Math.sin(a)));
            if (prev!=null) line(pose,lines,prev,point,MOTION);
            prev=point;
        }
        head(pose,lines,prev,v,u,MOTION);
    }
    private static void head(PoseStack pose,VertexConsumer lines,Vec3 tip,Vec3 forward,Vec3 side,int color) {
        Vec3 back=tip.subtract(forward.scale(.21));
        line(pose,lines,tip,back.add(side.scale(.115)),color);
        line(pose,lines,tip,back.subtract(side.scale(.115)),color);
    }
    private static void line(PoseStack pose,VertexConsumer lines,Vec3 a,Vec3 b,int color) {
        Vec3 n=b.subtract(a).normalize();
        vertex(pose.last(),lines,a,n,color);
        vertex(pose.last(),lines,b,n,color);
    }
    private static void vertex(PoseStack.Pose pose,VertexConsumer lines,Vec3 p,Vec3 n,int color) {
        lines.addVertex(pose,(float)p.x,(float)p.y,(float)p.z).setColor(color).setNormal(pose,(float)n.x,(float)n.y,(float)n.z);
    }
}
