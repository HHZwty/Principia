package principia;

import industry.foundation.Pos;

import industry.core.*;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** One read-only HUD in the existing goggles stream. Bit 7 selects instruments. Lower masks belong to goggles. */
final class Meter extends Item {
    enum Mode {
        SPEED("tachometer",128,0xff60e4c6,"轴转速实测"),
        TORQUE("torque_meter",129,0xffffc373,"整链负载扭矩估算"),
        POWER("power_meter",130,0xffa9baff,"整链加工功率估算");

        final String id,title;
        final int mask,color;
        Mode(String id,int mask,int color,String title) {
            this.id=id; this.mask=mask; this.color=color; this.title=title;
        }
    }

    private final Mode mode;
    Meter(Mode mode) { super(new Properties().stacksTo(1)); this.mode=mode; }

    static int held(Player player) {
        return player.getMainHandItem().getItem() instanceof Meter m ? m.mode.mask : 0;
    }
    static Mode mode(int mask) {
        return switch(mask) {
            case 128 -> Mode.SPEED;
            case 129 -> Mode.TORQUE;
            case 130 -> Mode.POWER;
            default -> null;
        };
    }

    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        lines.add(Component.literal(mode.title+" · 每 "+Observation.PERIOD+" tick").withColor(mode.color));
        lines.add(Component.literal("主手对准转轴 · 潜行查看测点与详情"));
    }

    private static String fmt(String pattern,Object... args) {
        return String.format(Locale.ROOT,pattern,args);
    }

    static void read(List<Observation.Row> rows,Mode mode,Workshop w,Pos p,Part part) {
        int color=mode.color;
        String title=mode.title+" · "+Observation.PERIOD+" tick";
        rows.add(new Observation.Row(color,fmt("%s · #%d",title,w.ticks()),title,3));
        rows.add(new Observation.Row(color,fmt("测点 %d, %d, %d · %s 轴",p.x(),p.y(),p.z(),part.axis()),"",0));
        if (part.kind()==Kind.FRAME || part.kind()==Kind.DRIVE_BELT) {
            rows.add(new Observation.Row(color,"请对准轴、齿轮或带轮"));
            return;
        }
        if (w.locked(p)) {
            rows.add(new Observation.Row(0xffff9077,"传动锁死 · 检查速比"));
            return;
        }
        var box=part.cvt();
        if (mode==Mode.SPEED) {
            double omega=w.speed(p);
            speed(rows,color,box==null?"":"输入 ",omega);
            if (box!=null) speed(rows,color,"输出 ",omega*box.ratio());
            return;
        }
        w.observe(p).ifPresent(train->{
            if (mode==Mode.TORQUE) {
                torque(rows,color,box==null?"本轴折算 ":"输入 ",train.shaft());
                if (box!=null) torque(rows,color,"输出 ",train.output(box).shaft());
                rows.add(new Observation.Row(color,"整链阻力矩幅值 · 各支路不可相加","",0));
            } else {
                rows.add(new Observation.Row(color,fmt("加工 %.2f kW",train.loadWatts()/1000)));
                rows.add(new Observation.Row(color,fmt("阻尼 %.1f W",train.lossWatts())));
                rows.add(new Observation.Row(color,fmt("轴系动能 %.2f kJ",train.energyJ()/1000),"",0));
            }
        });
    }

    private static void speed(List<Observation.Row> rows,int color,String end,double omega) {
        String rpm=fmt("%s%+.1f RPM",end,omega*30/Math.PI);
        rows.add(new Observation.Row(color,rpm+fmt(" · %+.2f rad/s",omega),rpm,2));
    }

    private static void torque(List<Observation.Row> rows,int color,String end,Diagnosis.Shaft shaft) {
        String load=fmt("%s%.2f kN·m",end,shaft.requiredTorque()/1000);
        rows.add(new Observation.Row(color,load,load,2));
        rows.add(new Observation.Row(color,fmt("启动能力 %.2f kN·m",Math.abs(shaft.signedStartingTorque())/1000),"",0));
    }
}
