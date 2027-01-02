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
    @SubscribeEvent public static void screens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        event.register(Principia.GOGGLE_MENU.get(), GoggleScreen::new);
    }
    private static final int FLOW=0xffbca6ff, BAD=0xffff7660, MOTION=0xff62ffde;
    private static Observation visible(Minecraft mc) {
        if (mc.player==null || mc.level==null || mc.screen!=null || mc.options.hideGui || !mc.options.getCameraType().isFirstPerson()
                || mc.getCameraEntity()!=mc.player || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return null;
        return Observation.current(mc.player,hit.getBlockPos());
    }
    private static final org.joml.Vector4f projection=new org.joml.Vector4f();
    private static Observation projected, cached;
    private static java.util.List<Observation.Row> brief=java.util.List.of();
    private static boolean left;

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        Minecraft mc=Minecraft.getInstance();
        var o=visible(mc);
        if (o==null || projected!=o || o.rows().isEmpty()) return;
        if (cached!=o) {
            cached=o;
            var chosen=o.rows().stream().filter(row->!row.brief().isEmpty())
                    .sorted(java.util.Comparator.comparingInt(Observation.Row::priority).reversed()).limit(3).toList();
            brief=o.rows().stream().filter(chosen::contains).limit(3).toList();
        }
        boolean expanded=mc.player.isShiftKeyDown();
        var rows=expanded ? o.rows() : brief;
        var g=event.getGuiGraphics();
        int sw=g.guiWidth(), sh=g.guiHeight(), width=0, height=rows.size()*11+6;
        for (var row:rows) width=Math.max(width,mc.font.width(expanded?row.text():row.brief())+14);
        float scale=Math.min(expanded?1f:.88f,Math.min((sw*.5f-23)/width,(sh-44f)/height));
        if (scale<=0) return;
        float cx=sw*(.5f+.5f*projection.x/projection.w), cy=sh*(.5f-.5f*projection.y/projection.w);
        // Dead zone prevents side flicker on the block centre line. Leave the reticle clear.
        if (Math.abs(cx-sw*.5f)>12) left=cx<sw*.5f;
        float x=left ? Math.max(5,Math.min(cx-18,sw*.5f-16)-width*scale)
                : Math.min(sw-5-width*scale,Math.max(cx+18,sw*.5f+16));
        float top=Math.clamp(cy-height*scale*.5f,5f,sh-33-height*scale);
        g.pose().pushPose();
        g.pose().translate(Math.round(x),Math.round(top),0);
        g.pose().scale(scale,scale,1);
        g.fill(0,0,width,height,expanded?0xe2111e27:0xb5101c25);
        int y=4;
        for (var row:rows) {
            g.fill(3,y,5,y+8,row.color());
            g.drawString(mc.font,expanded?row.text():row.brief(),9,y,row.color(),false);
            y+=11;
        }
        g.pose().popPose();
    }
    @SubscribeEvent public static void world(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var o=visible(mc);
        projected=null;
        if (o==null) return;
        var offset=Vec3.atCenterOf(o.target()).subtract(event.getCamera().getPosition());
        projection.set((float)offset.x,(float)offset.y,(float)offset.z,1f)
                .mul(event.getModelViewMatrix()).mul(event.getProjectionMatrix());
        if (projection.w>.001f && projection.isFinite()) projected=o;
        if (o.rotation()==null && o.path()==null) return;
        var pose=event.getPoseStack();
        var eye=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();
        var lines=buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        // Subtract in doubles before sending local float vertices, also near the world border.
        var origin=Vec3.atLowerCornerOf(o.target());
        pose.translate(origin.x-eye.x,origin.y-eye.y,origin.z-eye.z);
        if (o.rotation()!=null) {
            boolean large=mc.level.getBlockState(o.target()).getBlock() instanceof Observation.Target target && target.largeOverlay();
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
                var inlet=path.inlet().subtract(o.target());
                box(pose,lines,inlet,0xff72caff);
                var tip=center.add(feed.scale(1.37));
                line(pose,lines,center.subtract(feed.scale(1.37)),tip,color);
                head(pose,lines,tip,feed,normal,color);
                head(pose,lines,center.subtract(feed.scale(.72)),feed,normal,color);
                box(pose,lines,path.outlet().subtract(o.target()),color);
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
