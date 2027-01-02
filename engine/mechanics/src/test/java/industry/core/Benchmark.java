package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import static industry.core.Scenes.*;

/** 固定输入的单线程场景基准。仅测 Java 内核，不含 MC 世界读写。 */
public final class Benchmark {
    private Benchmark() {}
    private static final int WARMUP = 600, SAMPLES = 1500, REBUILDS = 30;
    private static final com.sun.management.ThreadMXBean MEMORY = allocationBean();
    private static final long THREAD = Thread.currentThread().getId();

    private static com.sun.management.ThreadMXBean allocationBean() {
        if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean
                && bean.isThreadAllocatedMemorySupported()) {
            if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
            return bean;
        }
        return null;
    }

    private static long bytes() {
        return MEMORY == null ? 0 : MEMORY.getThreadAllocatedBytes(THREAD);
    }

    private static void row(StringBuilder csv, String scene, String stage, long[] times, long alloc) {
        Arrays.sort(times);
        int n = times.length;
        csv.append(String.format(Locale.ROOT,"%s,%s,%d,%.6f,%.6f,%.6f,%.6f,%s%n",
                scene,stage,n,Arrays.stream(times).average().orElseThrow()/1e6,
                times[(int)Math.ceil(.95*n)-1]/1e6, times[(int)Math.ceil(.99*n)-1]/1e6,
                times[n-1]/1e6,alloc < 0 || MEMORY == null ? "" : Long.toString(alloc/n)));
    }

    private static void measure(StringBuilder csv, String scene, int mills, int frames, boolean active) {
        Workshop w = new Workshop();
        Lane[] lanes = new Lane[mills];
        for (int i=0; i<mills; i++) {
            Pos root = ROOT.offset(Axis.X, i*8);
            rolls(w, root,.49,3,40000,false);
            lanes[i] = new Lane(root, Axis.Z);
        }
        for (int i=0; i<frames; i++) w.place(new Pos(i%250, 8, i/250), Part.frame());
        w.commit();
        if (w.nips().size() != mills) throw new AssertionError("layout");

        long[] isolated = new long[REBUILDS];
        Pos remote = new Pos(-50,0,0);
        long isolatedBytes = 0;
        var original = w.nips();
        for (int i=-6; i<REBUILDS; i++) {
            long b = bytes();
            long t = System.nanoTime();
            if ((i&1)==0) w.place(remote, Part.frame()); else w.remove(remote);
            w.commit();
            if (w.nips()!=original) throw new AssertionError("isolated frame recompiled");
            if (i>=0) {
                isolated[i] = System.nanoTime()-t;
                isolatedBytes += bytes()-b;
            }
        }
        row(csv,scene,"frame_edit",isolated,isolatedBytes);
        // 真实重建：在首台轧机右端轴承旁增删传动轴，结束时恢复原布局。
        long[] rebuild = new long[REBUILDS];
        Pos edit = new Pos(2,0,0);
        long rebuildBytes = 0;
        for (int i=-6; i<REBUILDS; i++) {
            if ((i&1)==0) w.place(edit,Part.shaft(Axis.X)); else w.remove(edit);
            long b = bytes();
            long t = System.nanoTime();
            w.commit();
            int count = w.nips().size();
            long elapsed = System.nanoTime()-t;
            if (count!=mills || w.lastTouchedPositions()!=10) throw new AssertionError("expected 9 drive members + edit");
            if (i>=0) {
                rebuildBytes += bytes()-b;
                rebuild[i] = elapsed;
            }
        }
        row(csv,scene,"rebuild",rebuild,rebuildBytes);

        Workshop.Timings timing = new Workshop.Timings();
        long[] tick = new long[SAMPLES], load = tick.clone(), drive = tick.clone(), move = tick.clone();
        long tickBytes = 0;
        int fed=0, exited=0;
        for (int i=-WARMUP; i<SAMPLES; i++) {
            // 均匀错开，每个工位间隔 30 刻送料一次。输入、外部取料不计入 tick。
            if (active) {
                for (int j=Math.floorMod(i,30); j<mills; j+=30) {
                    if (!w.feed(lanes[j],1,STOCK)) throw new AssertionError("busy " + j);
                    fed++;
                }
            }
            long b = bytes();
            long t = System.nanoTime();
            w.tick(timing);
            long elapsed = System.nanoTime()-t;
            if (i>=0) {
                tickBytes += bytes()-b;
                tick[i]=elapsed;
                load[i]=timing.loadNs;
                drive[i]=timing.driveNs;
                move[i]=timing.transportNs;
            }
            exited += w.drainOutputs().size();
        }
        advance(w, 60);
        exited += w.drainOutputs().size();
        if (fed != exited) throw new AssertionError(fed + " fed vs " + exited + " out");
        row(csv,scene,"tick",tick,tickBytes);
        row(csv,scene,"load",load,-1);
        row(csv,scene,"drive",drive,-1);
        row(csv,scene,"transport",move,-1);
    }

    // Full billets drawn to 0.4 mm x 62.5 m. The sample window stays inside
    // the overlap, without admissions, handoffs or empty stands.
    private static void strips(StringBuilder csv,int lines,boolean triple) {
        Workshop w=new Workshop();
        int stands=triple ? 3 : 2;
        Lane[] starts=new Lane[lines];
        for (int i=0;i<lines;i++) {
            Pos p=ROOT.offset(Axis.X,i*8);
            starts[i]=new Lane(p,Axis.Z);
            for (int j=0;j<stands;j++) {
                Pos at=p.offset(Axis.Z,2*j);
                double ratio=j==0 ? 1 : triple && j==1 ? 4.0/3 : 2;
                rolls(w,at,.49,.5*ratio,60000/ratio,false);
                if (j==0) continue;
                w.place(at.offset(Axis.X,-1).offset(Axis.Y,-1),Part.frame());
                Pos belt=at.offset(Axis.Z,-1);
                w.place(belt,Part.belt(Axis.X,.25));
                w.place(belt.offset(Axis.X,-1),Part.motor(Axis.X,2,2000));
            }
        }
        w.commit();
        for (Lane l:starts) {
            Lane at=l;
            for (int j=stands;j>0;j--) {
                if (!w.setGapM(at,j*.0001)) throw new AssertionError("strip gaps");
                at=at.next(1).next(1);
            }
            if (!w.feed(l,1,Workpiece.steel(.1,.0004,62.5,1050))) throw new AssertionError("strip setup");
        }
        advance(w,WARMUP);
        for (Lane l:starts) {
            var s=w.strip(l).orElseThrow();
            if (s.state()!=Workshop.State.DUAL || s.stands()!=stands) throw new AssertionError("warmup");
        }
        long[] tick=new long[SAMPLES];
        long allocated=bytes();
        for (int i=0;i<SAMPLES;i++) {
            long start=System.nanoTime();
            w.tick();
            tick[i]=System.nanoTime()-start;
        }
        row(csv,(triple ? "triple" : "dual")+lines,"tick",tick,bytes()-allocated);
        for (Lane l:starts) {
            var s=w.strip(l).orElseThrow();
            if (s.state()!=Workshop.State.DUAL || s.stands()!=stands || s.consumedM()<30) throw new AssertionError("not moving");
        }
    }

    public static void main(String[] args) throws IOException {
        System.out.println(System.getProperty("java.vm.name")+" "+Runtime.version());
        StringBuilder csv = new StringBuilder("scene,stage,n,mean_ms,p95_ms,p99_ms,max_ms,bytes_per_op\n");
        measure(csv,"idle500",500,0,false);
        measure(csv,"active500",500,0,true);
        strips(csv,250,false);
        strips(csv,250,true);
        measure(csv,"mixed50000",500,43500,true);
        measure(csv,"dense50000",3846,2,true);
        System.out.print(csv);
        Files.writeString(Path.of("build/baseline.csv"),csv);
    }
}
