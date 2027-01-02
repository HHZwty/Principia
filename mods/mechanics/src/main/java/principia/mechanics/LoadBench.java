package principia.mechanics;

import industry.core.Workshop;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import static principia.mechanics.FactoryData.*;
import static principia.Wrench.say;

/** Bounded timings per instrumented workshop. No per-tick sorting, logging or persistence. */
final class LoadBench {
    private final long[] total=new long[100],step=new long[100];
    private int cursor,count;
    void add(long elapsed,long solve) {
        total[cursor]=elapsed;
        step[cursor]=solve;
        cursor=(cursor+1)%total.length;
        count=Math.min(count+1,total.length);
    }

    String summary() {
        if (count==0) return "等待首个样本";
        long[] sorted=Arrays.copyOf(total,count);
        Arrays.sort(sorted);
        long sum=0,solve=0;
        for (int i=0;i<count;i++) { sum+=total[i]; solve+=step[i]; }
        return String.format(Locale.ROOT,"本区工坊 %d 刻 · 平均 %.1f μs · P95 %.1f μs · 峰值 %.1f μs · 其中仿真均值 %.1f μs",
                count,sum/1000.0/count,sorted[(95*count-1)/100]/1000.0,sorted[count-1]/1000.0,solve/1000.0/count);
    }

    static void use(ServerLevel level,BlockPos at,BlockState state,Player player) {
        var data=of(level);
        Workshop w=data.at(at);
        var p=pos(at);
        if (!player.isShiftKeyDown()) {
            if (!level.mayInteract(player,at) || !player.mayBuild()) return;
            var next=state.cycle(MachineBlock.POWER);
            if (!level.setBlockAndUpdate(at,next)) return;
            var part=((MachineBlock)next.getBlock()).part(next);
            data.place(at,part);
            say(player,"负载 %.0f kN·m · 潜行右键看稳态读数和耗时",part.maxTorque()/1000);
            return;
        }
        var profile=data.profiles.get(w);
        if (profile==null) { say(player,"等待工坊采样"); return; }
        String status=w.holdCause(p)!=null ? "区块联锁" : w.locked(p) ? "速比冲突" :
                !w.powered(p) ? "未接动力" : w.speed(p)==0 ? "停转 · 检查制动或减载" : "运转";
        double torque=w.partsView().get(p).maxTorque();
        say(player,"%s · %+.2f RPM · 本台 %.0f kN·m · 吸收 %.2f kW",status,w.speed(p)*30/Math.PI,
                torque/1000,Math.abs(w.speed(p))*torque/1000);
        say(player,"%s",profile.summary());
    }
}
