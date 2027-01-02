package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import static industry.foundation.Axis.*;
import static industry.core.Scenes.*;

/** Identical harness for the alpha.7 and alpha.9 JARs; no Minecraft classes or network I/O. */
public final class InterlockBench {
    private InterlockBench() {}
    private static final int COUNT=16, TICKS=5000;
    private static volatile Object sink;
    private static void scenario(String name,boolean loaded,boolean gears,boolean observe) {
        Workshop w=new Workshop();
        var lanes=new Lane[COUNT];
        for (int i=0;i<COUNT;i++) {
            Pos p=new Pos(i*8,0,0);
            lanes[i]=new Lane(p,Z);
            if (!gears) rolls(w,p,.49,3,40000,false);
            else {
                w.place(p,Part.motor(X,3,60000));
                for(int j=0;j<2;j++) {
                    w.place(p.offset(X,j+1).offset(Y,j),Part.gear(X,60));
                    w.place(p.offset(X,j+1).offset(Y,j+1),Part.gear(X,20));
                }
                w.place(p.offset(X,3).offset(Y,2),Part.flywheel(X,1500));
            }
        }
        w.commit();
        if (loaded) for (Lane l:lanes) if (!w.feed(l,1,STOCK)) throw new AssertionError();
        var mem=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        long[] times=new long[5], bytes=new long[5];
        for(int run=-2;run<5;run++) {
            long b=mem.getCurrentThreadAllocatedBytes(), start=System.nanoTime();
            for(int t=0;t<TICKS;t++) {
                w.tickInterlocked();
                if (loaded && !w.pendingOutputs().isEmpty()) {
                    if(w.drainOutputs().size()!=COUNT) throw new AssertionError();
                    for (Lane l:lanes) if (!w.feed(l,1,STOCK)) throw new AssertionError();
                }
                if(observe) for(int j=t%4;j<COUNT;j+=4) {
                    sink=w.observe(lanes[j].pos()); sink=w.diagnose(lanes[j]);
                }
            }
            long delta=System.nanoTime()-start, allocated=mem.getCurrentThreadAllocatedBytes()-b;
            if(run>=0) { times[run]=delta/TICKS; bytes[run]=allocated/TICKS; }
        }
        Arrays.sort(times); Arrays.sort(bytes);
        System.out.printf(Locale.ROOT,"%s %.3f us/tick, %d B/tick%n",name,times[2]/1000.,bytes[2]);
    }
    public static void main(String[] args) {
        scenario("idle",false,false,false);
        scenario("loaded",true,false,false);
        scenario("9x",false,true,false);
        scenario("observed",true,false,true);
    }
}
