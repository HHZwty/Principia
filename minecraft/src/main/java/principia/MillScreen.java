package principia;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import java.util.Locale;
import static principia.MillControl.Mode.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import static principia.MillMenu.*;

@EventBusSubscriber(modid=Principia.ID, value=Dist.CLIENT)
public final class MillScreen extends AbstractContainerScreen<MillMenu> {
    private static final int WHITE=0xffedf6f4, DIM=0xffa4b9c4, TEAL=0xff71ece3, BRASS=0xffffbd66;
    private Button thin, normal, apply, next, take, feed, start, stop, emergency, direction, auto;
    private final Button[] steps=new Button[STEPS.length];
    private EditBox field;
    private int lastGap;
    @SubscribeEvent public static void register(RegisterMenuScreensEvent event) {
        event.register(Principia.GOGGLE_MENU.get(),GoggleScreen::new);
        event.register(Principia.MILL_MENU.get(),MillScreen::new);
        event.register(Principia.CVT_MENU.get(),CvtScreen::new);
        event.register(Principia.CUTTER_MENU.get(),CutterScreen::new);
        event.register(Principia.SHEAR_MENU.get(),ShearScreen::new);
    }
    private MillScreen(MillMenu menu, Inventory inv, Component title) {
        super(menu,inv,title);
        imageWidth=300; imageHeight=232;
    }
    private void send(int id) {
        if (minecraft.gameMode!=null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId,id);
    }
    private Button button(String label,int x,int y,int w,Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label),b -> action.run())
                .bounds(leftPos+x,topPos+y,w,18).build());
    }
    private int entered() {
        try { return new java.math.BigDecimal(field.getValue()).movePointRight(1).intValueExact(); }
        catch (NumberFormatException | ArithmeticException bad) { return -1; }
    }
    private void submit() {
        if (menu.value(OCCUPIED)==0 && entered()>=Steel.MIN && entered()<=Steel.MAX) {
            send(SET+entered()); setFocused(null);
        }
    }
    @Override protected void init() {
        super.init();
        lastGap=-1;
        field=addRenderableWidget(new EditBox(font,leftPos+58,topPos+30,43,16,Component.literal("辊隙 (mm)")));
        field.setMaxLength(4);
        field.setFilter(s -> s.matches("[0-9]{0,2}([.][0-9]?)?"));
        apply=button("应用",124,29,38,this::submit);
        thin=button("10 mm",168,29,57,() -> send(THIN));
        normal=button("20 mm",229,29,59,() -> send(NORMAL));
        String[] names={"−5","−1","−0.1","+0.1","+1","+5"};
        for (int i=0;i<steps.length;i++) {
            int id=STEP+i;
            steps[i]=button(names[i],12+i*46,50,44,() -> send(id));
        }
        next=button("换料",12,167,46,() -> send(NEXT));
        feed=button("送料",61,167,50,() -> send(FEED));
        take=button("取回工件",114,167,76,() -> send(TAKE));
        auto=button("",193,167,95,() -> send(AUTO));
        start=button("启动",12,189,55,() -> send(START));
        stop=button("收尾停机",70,189,77,() -> send(MillMenu.STOP));
        direction=button("",150,189,79,() -> send(REVERSE));
        emergency=button("",232,189,56,() -> send(menu.mode()==EMERGENCY ? RESET : ESTOP));
        containerTick();
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        boolean select=button==0 && !field.isFocused() && field.isMouseOver(x,y);
        boolean handled=super.mouseClicked(x,y,button);
        if (select && field.isFocused()) {
            field.moveCursorToEnd(false);
            field.setHighlightPos(0);
        }
        return handled;
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (field.isFocused() && key!=256) {
            if (key==257 || key==335) { submit(); return true; }
            if (field.keyPressed(key,scan,mods) || key!=258) return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override protected void containerTick() {
        int gap=menu.value(GAP);
        boolean busy=menu.value(OCCUPIED)!=0;
        if (gap!=lastGap) { lastGap=gap; field.setValue(Steel.mm(gap)); }
        field.setEditable(!busy);
        thin.active=!busy && gap!=100; normal.active=!busy && gap!=200;
        apply.active=!busy && entered()>=Steel.MIN && entered()<=Steel.MAX && entered()!=gap;
        for (int i=0;i<steps.length;i++) steps[i].active=!busy && gap+STEPS[i]>=Steel.MIN && gap+STEPS[i]<=Steel.MAX;
        next.active=!busy && menu.value(STOCK)>0;
        take.active=busy && menu.value(RESERVED)==0;
        feed.active=!busy && menu.status()==Status.IDLE && menu.value(STOCK)>gap;
        start.active=menu.mode()==MillControl.Mode.STOP || menu.mode()==FINISH;
        stop.active=menu.mode()==RUN;
        direction.active=!busy && menu.mode()==MillControl.Mode.STOP && menu.value(STILL)!=0 && (menu.value(SHARED)==0 || menu.value(REV)!=0);
        emergency.active=menu.mode()!=EMERGENCY || menu.value(STILL)!=0;
        direction.setMessage(Component.literal(menu.value(REV)==0 ? "切至反转" : "切至正转"));
        auto.setMessage(Component.literal(menu.value(AUTOMATIC)==0 ? "自动送料：关" : "自动送料：开"));
        emergency.setMessage(Component.literal(menu.mode()==EMERGENCY ? "复位" : "急停").withStyle(net.minecraft.ChatFormatting.RED));
    }
    private String hint() {
        if (field.isFocused() && (entered()<Steel.MIN || entered()>Steel.MAX)) return "输入 0.1–20.0 mm，保留一位小数，回车确认";
        if (menu.value(MISSING)!=0) return "检查轴承及侧面机架 · 相对所点辊 ("+menu.value(SUPPORT_X)+", "+menu.value(SUPPORT_Y)+", "+menu.value(SUPPORT_Z)+")";
        return switch (menu.status()) {
            case IDLE -> menu.value(STOCK)==0 ? "背包无钢料 · 可用漏斗对准轧辊并开启自动送料" :
                    menu.value(STOCK)<=menu.value(GAP) ? "辊隙须小于来料厚度，请换料或调小辊隙" :
                    menu.value(DEMAND)==0 ? "压下量过大，建议分道次轧制" :
                    menu.value(DEMAND)>=menu.value(CAPACITY) ? "预计堵转 · 提高扭矩或分道次轧制" :
                    menu.value(SHARED)!=0 ? "共轴各道一起启停 · 辊隙和自动送料各自设置" : "换料可轮选背包中的钢坯和钢板 · 空机停稳后可换向";
            case STRIP_WAIT -> "检查后架自动送料、空位、辊隙及输送带动力";
            case DUAL -> "同一张带材 · 架号从当前持料架起算，只能在该架取回";
            case PILEUP -> "调快后架或调慢前架 · 匹配后自动续轧";
            case TENSION -> "调慢后架或调快前架 · 匹配后自动续轧";
            case STRIP_STOPPED -> "检查两架和输送带的动力、负载及旋向";
            case RUNNING -> "有料锁定辊隙 · 取回会取消本次加工";
            case FINISH -> "停止接收新工件，等同轴各道完成后停机";
            case STALLED -> "扳手潜行右键动力源换档，或取回后分道次轧制";
            case BLOCKED -> "移除出口障碍或取回钢板";
            case DRIVE -> "检查动力源、齿轮与轴向";
            case BROKEN -> "检查两端支撑";
            case WRONG -> "检查两辊旋向 · 旧版卡料请取回后重新送料";
            case NO_GRIP -> "取回工件，增大辊隙后分道次轧制";
            case STOPPED -> menu.value(SHARED)!=0 ? "共用传动轴不支持独立反转" : "停稳且空机可换向 · 启动后恢复送料";
            case INTERLOCK -> "用观察扳手检查邻区块和跨界连接";
            case EMERGENCY -> "复位后保持停机，需再次启动才能运行";
        };
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x,y,x+300,y+232,0xff0e171f);
        g.fill(x+1,y+1,x+299,y+231,0xff546d78);
        g.fill(x+2,y+2,x+298,y+230,0xff1b2a35);
        g.fill(x+2,y+2,x+298,y+22,0xff24464d);
        g.fill(x+2,y+22,x+298,y+24,0xffc28944);
        g.fill(x+12,y+73,x+288,y+162,0xff101d27);
        g.fill(x+19,y+93,x+281,y+98,0xff374955);
        g.fill(x+19,y+93,x+19+262*menu.value(PROGRESS)/100,y+98,TEAL);
        g.fill(x+19,y+116,x+281,y+117,0xff344855);
    }
    private void text(GuiGraphics g,String s,int x,int y,int color,int width) {
        g.drawString(font,font.plainSubstrByWidth(s,width),x,y,color,false);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        int gap=menu.value(GAP), gauge=menu.value(GAUGE), flow=menu.value(FLOW);
        String axis=switch(Math.abs(flow)) {case 1 -> "X"; case 2 -> "Y"; default -> "Z";};
        String outlet=flow==0?"—":(flow>0?"+":"−")+axis;
        text(g,title.getString(),12,8,WHITE,92);
        text(g,(menu.value(REV)==0?"正转":"反转")+"  ·  出口 "+outlet,109,8,TEAL,110);
        String rpm=menu.value(RPM)+" RPM";
        text(g,rpm,288-font.width(rpm),8,WHITE,70);
        text(g,"辊隙",13,34,BRASS,41); text(g,"mm",105,34,DIM,18);
        Status status=menu.status();
        text(g,status.label,19,79,status==Status.IDLE || status==Status.RUNNING || status==Status.DUAL ? TEAL : BRASS,133);
        text(g,"设定 "+Steel.mm(gap)+" mm",157,79,WHITE,90);
        String pct=menu.value(PROGRESS)+"%"; text(g,pct,281-font.width(pct),79,TEAL,35);
        int need=menu.value(DEMAND), max=menu.value(CAPACITY);
        String load=max==0 ? "—" : Math.round(100.0*need/max)+"%";
        text(g,String.format(Locale.ROOT,"%s首轴 %.1f / %.1f kN·m    负载 %s",menu.value(OCCUPIED)==0?"预计":"",need/10.,max/10.,load),19,103,need>max ? BRASS : DIM,262);
        int units=menu.value(UNITS_LO)+(menu.value(UNITS_HI)<<15);
        if (gauge>0 && gap>0 && units>0 && units<=Steel.FULL && (gauge!=Steel.BILLET || units==Steel.FULL)) {
            Steel input=new Steel(gauge,units,menu.value(REMNANT)!=0);
            boolean done=status==Status.BLOCKED || menu.value(PROGRESS)==100;
            String name=menu.value(RESERVED)!=0?"带头":done?"成品":menu.value(OCCUPIED)!=0?"在机":menu.value(STOCK)==0?"示例":"选料";
            String mass=input.massText();
            text(g,name+" "+input.label()+"  "+input.dimensions(),19,123,WHITE,256-font.width(mass));
            text(g,mass,281-font.width(mass),123,WHITE,font.width(mass));
            Steel output=done || gap>=gauge ? input : new Steel(gap,units,input.remnant());
            String result=done ? "已完成  "+output.label()+" ×1 · 可取回" : gap>=gauge ? "不能轧制 · 辊隙须小于来料厚度" :
                    "预计  "+output.label()+" ×1  ·  "+Steel.mm(gap)+" × "+output.lengthText()+" mm";
            if (menu.value(STANDS)>0) {
                double target=(menu.value(TARGET)+(menu.value(TARGET_HI)<<15))/1000.;
                int pair=menu.value(PAIR);
                String actual=Math.abs(menu.value(RATIO))==32767 ? "超量程" : String.format(Locale.ROOT,"%.3f",menu.value(RATIO)/1000.);
                result=String.format(Locale.ROOT,"%d 架 · %d→%d 线速比  %s → %.3f  ±1%%",
                        menu.value(STANDS),pair,pair+1,actual,target);
            }
            text(g,result,19,140,TEAL,262);
        }
        text(g,hint(),12,214,BRASS,277);
    }
}
