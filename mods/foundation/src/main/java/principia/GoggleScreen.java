package principia;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import static principia.Goggles.MODULES;

final class GoggleScreen extends AbstractContainerScreen<GoggleMenu> {
    private final Button[] toggles=new Button[MODULES.length];
    GoggleScreen(GoggleMenu menu,Inventory inv,Component title) {
        super(menu,inv,title); imageWidth=274; imageHeight=230;
    }
    @Override protected void init() {
        super.init();
        for (var m:MODULES) toggles[m.ordinal()]=addRenderableWidget(Button.builder(Component.empty(),b->{
            if (minecraft.gameMode!=null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId,menu.command(m));
        }).bounds(leftPos+204,topPos+39+33*m.ordinal(),54,20).build());
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        for (var m:MODULES) {
            Button b=toggles[m.ordinal()];
            boolean on=m.in(menu.installed());
            b.active=on || m.in(menu.available());
            b.setMessage(Component.literal(on ? "拆下" : b.active ? "安装" : "缺模块"));
        }
        super.render(g,mx,my,partial);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x,y,x+274,y+230,0xff0c151d);
        g.fill(x+1,y+1,x+273,y+229,0xff536b76);
        g.fill(x+2,y+2,x+272,y+228,0xff192933);
        g.fill(x+2,y+2,x+272,y+26,0xff23434a);
        g.fill(x+2,y+26,x+272,y+28,0xffca8e49);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        g.renderItem(Principia.GOGGLES.get().getDefaultInstance(),10,6);
        g.drawString(font,"工程师护目镜  /  模块装配",32,10,0xffedf6f4,false);
        g.drawString(font,"HUD   "+Integer.bitCount(menu.installed())+" / "+MODULES.length,206,10,0xff70e5da,false);
        for (var m:MODULES) {
            int y=34+m.ordinal()*33;
            boolean on=m.in(menu.installed());
            g.fill(10,y,199,y+30,on?0xff203a43:0xff111f29);
            g.fill(10,y,12,y+30,on?m.color:0xff415865);
            g.renderItem(m.item.get().getDefaultInstance(),18,y+7);
            g.drawString(font,m.name,42,y+4,m.color,false);
            g.drawString(font,m.description,42,y+17,0xffadbfca,false);
            if (on) g.drawString(font,"ON",178,y+4,m.color,false);
        }
        g.drawString(font,menu.full()?"背包已满，模块还在镜内。":"从背包装卸  ·  关闭后右键佩戴，准星对准零件",12,212,menu.full()?0xffffb35e:0xffa5c5cc,false);
    }
}
