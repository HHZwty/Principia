package principia.mechanics;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class ShearScreen extends AbstractContainerScreen<ShearMenu> {
    private static final int LIGHT=0xffedf6f4, GRAY=0xffa4b9c4, TEAL=0xff71ece3, GOLD=0xffffbd66;
    private EditBox field;
    private Button cut;
    ShearScreen(ShearMenu menu,Inventory inv,Component title) {
        super(menu,inv,title);
        imageWidth=300; imageHeight=204;
    }
    private int length() { return field.getValue().isEmpty() ? 0 : Integer.parseInt(field.getValue()); }
    private void submit() {
        if (menu.preview(length())!=null && minecraft.gameMode!=null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,menu.command(length()));
            setFocused(null);
        }
    }
    @Override protected void init() {
        super.init();
        field=addRenderableWidget(new EditBox(font,leftPos+65,topPos+57,52,16,Component.literal("刀位 mm")));
        field.setMaxLength(6);
        field.setFilter(t -> t.matches("[0-9]{0,6}"));
        field.setValue("500");
        addRenderableWidget(Button.builder(Component.literal("500 mm"),b -> field.setValue("500"))
                .bounds(leftPos+145,topPos+56,62,18).build());
        cut=addRenderableWidget(Button.builder(Component.literal("剪一刀"),b -> submit())
                .bounds(leftPos+211,topPos+56,76,18).build());
        containerTick();
    }
    @Override protected void containerTick() { cut.active=menu.preview(length())!=null; }
    @Override public boolean mouseClicked(double x,double y,int button) {
        boolean select=button==0 && !field.isFocused() && field.isMouseOver(x,y);
        boolean handled=super.mouseClicked(x,y,button);
        if (select && field.isFocused()) { field.moveCursorToEnd(false); field.setHighlightPos(0); }
        return handled;
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (field.isFocused() && key!=256) {
            if (key==257 || key==335) { submit(); return true; }
            if (field.keyPressed(key,scan,mods) || key!=258) return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x,y,x+300,y+204,0xff0e171f);
        g.fill(x+1,y+1,x+299,y+203,0xff546d78);
        g.fill(x+2,y+2,x+298,y+202,0xff1b2a35);
        g.fill(x+2,y+2,x+298,y+22,0xff24464d);
        g.fill(x+2,y+22,x+298,y+24,0xffc28944);
        g.fill(x+12,y+84,x+288,y+175,0xff101d27);
        g.fill(x+21,y+94,x+279,y+104,0xff475c6c);
        Steel s=menu.input();
        if (menu.preview(length())!=null) {
            int pos=x+21+Math.clamp(Math.round(258*length()/s.lengthMm()),1,257);
            g.fill(x+21,y+94,pos,y+104,0xff29968e);
            g.fill(pos,y+90,pos+1,y+108,GOLD);
        }
    }
    private void text(GuiGraphics g,String s,int x,int y,int color) {
        g.drawString(font,font.plainSubstrByWidth(s,288-x),x,y,color,false);
    }
    private void part(GuiGraphics g,String prefix,Steel s,int y,int color) {
        text(g,prefix+"  "+s.label()+"  ·  "+s.lengthText()+" mm",21,y,color);
        String mass=s.massText();
        text(g,mass,279-font.width(mass),y,LIGHT);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        text(g,"手动定尺剪切",13,8,LIGHT);
        text(g,"切缝 0 mm  ·  无损",190,8,GOLD);
        Steel s=menu.input();
        if (s==null) return;
        text(g,s.label()+"  "+s.dimensions()+"  ·  "+s.massText(),13,35,LIGHT);
        text(g,"刀位",14,61,GOLD); text(g,"mm",123,61,GRAY);
        var parts=menu.preview(length());
        if (parts==null) {
            boolean exact=length()>0 && length()*s.gauge()==s.units();
            text(g,exact ? "已是所需长度，不必再剪。" : "刀位须是小于板长的正整数（mm）。",21,121,GOLD);
            text(g,"当前："+s.label()+"  ·  "+s.massText()+"  ·  保留在背包",21,144,GRAY);
        } else {
            part(g,"切下",parts.head(),117,TEAL);
            part(g,"剩下",parts.tail(),138,LIGHT);
            text(g,"两段均保留原板宽度、厚度和温度",21,157,GRAY);
        }
        text(g,menu.full() ? "背包放不下两段，未剪切。请先腾出空间。" : "每次只剪一刀，继续操作时选中剩下的一段。",13,184,menu.full()?GOLD:TEAL);
    }
}
