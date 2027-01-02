package principia.mechanics;

import industry.core.Cvt;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import com.mojang.blaze3d.platform.InputConstants;
import static principia.mechanics.CvtMenu.*;

final class CvtScreen extends AbstractContainerScreen<CvtMenu> {
    private static final int WHITE=0xffedf6f4, GRAY=0xffaac2d0, TEAL=0xff71ece3,
            GOLD=0xffffbd66, RED=0xffff9077, INK=0xff101d27;
    private final Button[] steps=new Button[6];
    private Button apply,reset,lock;
    private EditBox field;
    private boolean sliding;
    private double lastTarget=Double.NaN;

    CvtScreen(CvtMenu menu,Inventory inv,Component title) {
        super(menu,inv,title);
        imageWidth=304; imageHeight=230;
    }
    private Button button(String label,int x,int y,int w,Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label),b->action.run())
                .bounds(leftPos+x,topPos+y,w,19).build());
    }
    @Override protected void init() {
        super.init();
        String draft=field==null ? "" : field.getValue();
        field=addRenderableWidget(new EditBox(font,leftPos+14,topPos+153,128,17,Component.literal("目标倍率")));
        field.setMaxLength(32);
        field.setValue(draft);
        field.setResponder(s->refresh());
        apply=button("应用",149,152,43,this::apply);
        reset=button("复位",196,152,42,()->field.setValue("1"));
        lock=button("锁定",242,152,50,()->send(menu.flag(PROTECTED)?UNLOCK:LOCK,0));
        int[] increments={-100,-10,-1,1,10,100};
        for (int i=0;i<steps.length;i++) {
            int delta=increments[i];
            String label=(delta>0?"+":"-")+Math.abs(delta)/1000.0;
            steps[i]=button(label,12+i*47,178,45,()->{
                double value=draft();
                double base=Cvt.valid(value)?value:menu.target();
                double next=java.math.BigDecimal.valueOf(base).add(java.math.BigDecimal.valueOf(delta,3)).doubleValue();
                field.setValue(precise(Math.clamp(next,Cvt.MIN,Cvt.MAX)));
            });
        }
        containerTick();
    }
    private double draft() { return Cvt.parse(field.getValue()); }
    private void setMillis(int n) { field.setValue(Double.toString(Math.clamp(n,500,2000)/1000.0)); }
    private boolean editable() { return menu.flag(READY) && !menu.flag(PROTECTED); }
    private void refresh() {
        boolean legal=Cvt.valid(draft());
        field.setTextColor(legal ? WHITE : RED);
        apply.active=editable() && legal;
    }
    private void send(int action,double target) {
        PacketDistributor.sendToServer(new Command(menu.containerId,action,target));
    }
    private void apply() {
        double value=draft();
        if (editable() && Cvt.valid(value)) send(APPLY,value);
    }
    private static String precise(double n) {
        for(int d=2;d<=64;d++) {
            long a=Math.round(n*d);
            if (n==a/(double)d && a%d!=0 && n!=Math.rint(n*1000)/1000) return a+"/"+d;
        }
        return Double.toString(n);
    }
    @Override protected void containerTick() {
        if (menu.flag(READY) && (menu.target()!=lastTarget || menu.flag(PROTECTED))) {
            lastTarget=menu.target();
            if (draft()!=lastTarget) field.setValue(precise(lastTarget));
        }
        lock.active=menu.flag(READY);
        lock.setMessage(Component.literal(menu.flag(PROTECTED)?"解锁":"锁定"));
        field.setEditable(editable()); reset.active=editable();
        for (var step:steps) step.active=editable();
        refresh();
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (field.isFocused() && key!=InputConstants.KEY_ESCAPE) {
            if (key==InputConstants.KEY_RETURN || key==InputConstants.KEY_NUMPADENTER) apply();
            else field.keyPressed(key,scan,mods);
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    private void slide(double x) { setMillis(500+(int)Math.round(Math.clamp((x-leftPos-18)/268,0,1)*1500)); }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if (editable() && button==0 && y>=topPos+117 && y<topPos+134 && x>=leftPos+12 && x<leftPos+292) {
            sliding=true; slide(x); return true;
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (sliding && editable()) { slide(x); return true; }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (sliding) { sliding=false; return true; }
        return super.mouseReleased(x,y,button);
    }
    private static void disk(GuiGraphics g,int x,int y,int r,int color) {
        for (int i=-r;i<=r;i++) {
            int span=(int)Math.sqrt(r*r-i*i);
            g.fill(x-span,y+i,x+span+1,y+i+1,color);
        }
    }
    private static void pulley(GuiGraphics g,int x,int y,int r,int color) {
        disk(g,x,y,r,color); disk(g,x,y,r-2,0xff294050); disk(g,x,y,3,color);
    }
    private int knob(double ratio) { return leftPos+18+(int)Math.round(268*(ratio-.5)/1.5); }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x,y,x+304,y+230,0xff546d78);
        g.fill(x+1,y+1,x+303,y+229,0xff1b2a35);
        g.fill(x+2,y+2,x+302,y+22,0xff24464d);
        g.fill(x+2,y+22,x+302,y+24,0xffc28944);
        g.fill(x+12,y+30,x+292,y+87,INK);
        int a=(int)Math.round(33*menu.current()/(1+menu.current())), b=33-a;
        for (int i=0;i<=46;i++) {
            int dy=a+(b-a)*i/46;
            for (int sign=-1;sign<=1;sign+=2) g.fill(x+129+i,y+57+sign*dy,x+130+i,y+59+sign*dy,GRAY);
        }
        pulley(g,x+129,y+58,a,GOLD); pulley(g,x+175,y+58,b,TEAL);
        g.fill(x+14,y+109,x+290,y+113,INK);
        g.fill(x+14,y+109,x+14+(int)(276*Math.min(1,menu.load()/100)),y+113,menu.load()>=100?RED:TEAL);
        g.fill(x+18,y+124,x+287,y+128,0xff526e7b);
        int live=knob(menu.current());
        g.fill(live-1,y+119,live+2,y+132,TEAL);
        double n=draft(); int cursor=knob(Cvt.valid(n)?n:menu.target());
        g.fill(cursor-3,y+120,cursor+4,y+131,editable()?GOLD:GRAY);
    }
    private static String fmt(String format,Object... values) { return String.format(Locale.ROOT,format,values); }
    private void text(GuiGraphics g,String s,int x,int y,int color) { g.drawString(font,s,x,y,color,false); }
    private void right(GuiGraphics g,String s,int y,int color) { text(g,s,287-font.width(s),y,color); }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        double in=menu.input(), out=in*menu.current();
        text(g,title.getString(),12,8,WHITE);
        String status=!menu.flag(READY)?"同步中":menu.flag(CONFLICT)?"速比冲突 · 锁死":!menu.flag(DRIVE)?"无动力 · 暂停":
                menu.load()>=100?"整链过载":menu.flag(GOVERNED)?"限速中":menu.target()!=menu.current()?"调速中":in==0?"停转":"运行中";
        right(g,status,8,menu.flag(CONFLICT)||menu.load()>=100?RED:TEAL);
        text(g,"黄端  /  输入",18,36,GOLD); right(g,"青端  /  输出",36,TEAL);
        text(g,fmt("%+.2f RPM",in*30/Math.PI),18,53,WHITE); right(g,fmt("%+.2f RPM",out*30/Math.PI),53,WHITE);
        text(g,fmt("%+.3f rad/s",in),18,70,GRAY); right(g,fmt("%+.3f rad/s",out),70,GRAY);
        text(g,fmt("当前 %.4f×",menu.current()),14,94,TEAL);
        text(g,fmt("目标 %.4f×",menu.target()),106,94,GOLD);
        right(g,fmt("整链负载 %.1f%%",menu.load()),94,menu.load()>=100?RED:WHITE);
        text(g,"0.5×",14,136,GRAY); text(g,"1×",102,136,GRAY); text(g,"1.5×",188,136,GRAY); right(g,"2×",136,GRAY);
        String tip=menu.flag(PROTECTED)?"目标已锁定 · 解锁后可调速，传动不受影响":!Cvt.valid(draft())?"请输入 0.5 到 2 的小数或分数，例如 4/3":
                draft()!=menu.target()?"待应用 · 按回车或点击应用，复位将草稿改为 1×":"拖动或输入 4/3 · 按回车应用 · 增速会降低输出扭矩";
        text(g,tip,13,209,Cvt.valid(draft())?GRAY:RED);
    }
}
