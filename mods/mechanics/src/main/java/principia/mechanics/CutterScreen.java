package principia.mechanics;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import static principia.mechanics.CutterMenu.*;

final class CutterScreen extends AbstractContainerScreen<CutterMenu> {
    private static final int LIGHT=0xffedf6f4, GRAY=0xffa4b9c4, TEAL=0xff71ece3, GOLD=0xffffbd66;
    private Button next,feed,take,brake,auto;
    CutterScreen(CutterMenu menu,Inventory inv,Component title) {
        super(menu,inv,title);
        imageWidth=300; imageHeight=222;
    }
    private Button button(String label,int x,int y,int width,java.util.function.IntSupplier command) {
        return addRenderableWidget(Button.builder(Component.literal(label),b->{
            if (minecraft.gameMode!=null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId,command.getAsInt());
        }).bounds(leftPos+x,topPos+y,width,19).build());
    }
    @Override protected void init() {
        super.init();
        next=button("换规格",12,147,78,()->NEXT);
        feed=button("送入一件",94,147,95,()->feedCommand(menu.plate(STOCK)));
        take=button("取回剩料",193,147,95,()->TAKE);
        brake=button("制动",12,173,135,()->menu.value(BRAKED)==0 ? STOP : START);
        auto=button("自动送料",153,173,135,()->menu.value(AUTOMATIC)==0 ? AUTO : MANUAL);
        containerTick();
    }
    @Override protected void containerTick() {
        next.active=menu.plate(STOCK)!=null;
        feed.active=next.active && menu.status()==Status.EMPTY && menu.plate(INSIDE)==null;
        take.active=menu.plate(INSIDE)!=null;
        brake.setMessage(Component.literal(menu.value(BRAKED)==0 ? "制动停机" : "解除制动 / 启动"));
        auto.setMessage(Component.literal("自动送料："+(menu.value(AUTOMATIC)==0 ? "关" : "开")));
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x,y,x+300,y+222,0xff0e171f);
        g.fill(x+1,y+1,x+299,y+221,0xff546d78);
        g.fill(x+2,y+2,x+298,y+220,0xff1b2a35);
        g.fill(x+2,y+2,x+298,y+22,0xff24464d);
        g.fill(x+2,y+22,x+298,y+24,0xffc28944);
        g.fill(x+12,y+32,x+288,y+108,0xff101d27);
        g.fill(x+20,y+95,x+280,y+100,0xff475c6c);
        g.fill(x+20,y+95,x+20+260*menu.value(PROGRESS)/1000,y+100,0xff30baaa);
    }
    private void text(GuiGraphics g,String s,int x,int y,int color) {
        g.drawString(font,font.plainSubstrByWidth(s,288-x),x,y,color,false);
    }
    private void right(GuiGraphics g,String s,int y,int color) { text(g,s,280-font.width(s),y,color); }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        boolean rotary=menu.value(STOP_MM)==0;
        Status status=menu.status();
        text(g,title.getString()+"  /  控制台",13,8,LIGHT);
        right(g,status.label,8,
                status==Status.CUT || status==Status.WAIT || status==Status.EMPTY ? TEAL : GOLD);
        String flow=switch(menu.value(FLOW)) {
            case 1 -> "北进 → 南出"; case -1 -> "南进 → 北出";
            case 2 -> "西进 → 东出"; case -2 -> "东进 → 西出";
            default -> "流向未定";
        };
        text(g,flow,20,40,LIGHT);
        int pitch=menu.number(PITCH);
        right(g,(rotary ? "瞬时刀距  " : "定尺  ")+(pitch==0 ? "—" : Steel.mm(pitch)+" mm"),40,GOLD);
        text(g,"送料轴  "+menu.value(FEED_RPM)/10.0+" RPM",20,59,TEAL);
        right(g,rotary ? "刀轴  "+menu.value(KNIFE_RPM)/10.0+" RPM" : "短余料向下排出",59,TEAL);
        Steel piece=menu.plate(INSIDE), stock=menu.plate(STOCK);
        text(g,"机内  "+(piece==null ? "空" : piece.label()+"  "+piece.dimensions()),20,76,LIGHT);
        text(g,"本刀  "+menu.value(PROGRESS)/10+"%",20,86,GRAY);
        if (piece!=null) right(g,piece.massText(),86,GRAY);
        text(g,"背包选料  /  板厚 ≤ 20 mm",14,116,GRAY);
        if (stock!=null) right(g,stock.label()+" × "+menu.value(COUNT),116,GOLD);
        text(g,stock!=null ? stock.dimensions()+"  ·  "+stock.massText() : rotary ? "暂无钢板，请先轧制热钢坯" : "暂无合适钢板，请检查板长和定尺",14,132,LIGHT);
        String tip=menu.value(FULL)!=0 && piece!=null ? "背包已满，请腾出一格再取料" :
                status==Status.BRAKE ? "制动保留本刀进度，也会停住共轴设备" :
                status==Status.DIRECTION ? "检查双轴旋向与送料方向，必要时先取料" :
                rotary ? "换齿轮调刀距  ·  刀轴顶部或下辊入口接漏斗" : "空仓时潜行持扳手换档  ·  下方留空排余料";
        text(g,tip,14,201,menu.value(FULL)!=0 ? GOLD : GRAY);
    }
}
