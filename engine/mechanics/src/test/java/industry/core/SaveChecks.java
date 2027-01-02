package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static industry.foundation.Axis.*;
import static industry.core.Scenes.*;
import static industry.core.LifecycleChecks.check;

final class SaveChecks {
    private SaveChecks() {}

    private static void same(Workshop a, Workshop b) throws IOException {
        check(Arrays.equals(a.snapshot(),b.snapshot()),"diverged at tick "+a.ticks());
    }

    private static void corrupt(byte[] bytes) {
        try {
            Workshop.restore(bytes);
            throw new AssertionError("corrupt file accepted");
        } catch (IOException expected) {
            check(expected.getMessage()!=null,"missing error");
        }
    }

    private static void resume() throws IOException {
        Workshop a = mill();
        a.watchSpeed(ROOT,ROOT.offset(X,1),7);
        a.place(new Pos(10,0,0),Part.motor(X,-2,500));
        a.place(new Pos(11,0,0),Part.gear(X,20));
        a.place(new Pos(11,1,0),Part.gear(X,60));
        advance(a,30);
        a.place(new Pos(12,1,0),Part.flywheel(X,50));
        check(a.setGapM(ENTRY,.0199) && a.feed(ENTRY,1,STOCK),"prepare mill");
        advance(a,8);
        check(a.read(ENTRY).orElseThrow().state()==Workshop.State.MOVING,"not moving");
        Path file = Files.createTempFile(Path.of("build"),"checkpoint-",".bin");
        try {
            a.save(file);
            Workshop b = Workshop.load(file);
            same(a,b);
            for (long wrong : new long[]{a.ticks()-1, a.ticks()+1}) {
                try {
                    b.advance(new industry.foundation.SimulationStep(wrong));
                    throw new AssertionError("accepted out-of-order interval");
                } catch (IllegalStateException expected) {
                    same(a,b);
                }
            }
            for (int i=0; i<120; i++) {
                if (i==40) {
                    check(a.feed(ENTRY,1,STOCK) && b.feed(ENTRY,1,STOCK),"second feed");
                    a.remove(new Pos(12,1,0));
                    b.remove(new Pos(12,1,0));
                }
                a.tick();
                b.advance(new industry.foundation.SimulationStep(a.ticks()-1));
                same(a,b);
                check(a.pendingOutputs().equals(b.pendingOutputs()),"outputs");
            }
            check(a.pendingOutputs().size()==2,"output count");
            b.save(file);
            same(a,Workshop.load(file));
            byte[] data = Files.readAllBytes(file);
            corrupt(Arrays.copyOf(data,9));
            data[18]^=1;
            corrupt(data);
            data[7]^=1;
            corrupt(data);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void blocked() throws IOException {
        Workshop w = mill();
        w.place(ROOT.offset(Z,1),Part.frame());
        check(w.feed(ENTRY,1,STOCK),"feed");
        advance(w,70);
        check(w.read(ENTRY).orElseThrow().state()==Workshop.State.OUTPUT_BLOCKED,"not blocked");
        Workshop restored = Workshop.restore(w.snapshot());
        same(w,restored);
        restored.remove(ROOT.offset(Z,1));
        restored.tick();
        var out = restored.pendingOutputs().get(0);
        check(out.piece().length()==1.25 && restored.collect(out,1).isPresent(),"double processing");
        check(restored.pendingOutputs().isEmpty(),"double output");
        check(restored.feed(ENTRY,1,STOCK),"reload");
        restored.remove(ROOT);
        Workshop refund = Workshop.restore(restored.snapshot());
        var pending = refund.pendingOutputs().get(0);
        check(pending.reason()==Workshop.Reason.DISMANTLED && refund.reclaim(pending).orElseThrow().equals(STOCK),
                "refund lost");
    }

    private static void handoff() throws IOException {
        Workshop w = mill();
        check(w.setGapM(ENTRY,.005),"gap");
        var raw = new ProductCatalog.Standard(Workpiece.Material.IRON,750000,.04,.006).one();
        for (int i=0;i<2;i++) {
            check(w.feed(ENTRY,1,raw),"iron");
            advance(w,100);
        }
        var pending = w.pendingOutputs();
        var first = w.preview(pending.get(0)).orElseThrow();
        var second = w.preview(pending.get(1)).orElseThrow();
        check(w.confirm(first,0).isEmpty() && w.pendingOutputs().size()==2,"reject");
        check(w.confirm(first,1).orElseThrow().residueMg()==250000,"first");
        check(w.confirm(first,2).isEmpty() && w.confirm(second,2).isEmpty(),"stale offer");
        Workshop b = Workshop.restore(w.snapshot());
        same(w,b);
        check(b.confirm(w.preview(pending.get(1)).orElseThrow(),2).isEmpty(),"old handle");
        var fresh = b.preview(b.pendingOutputs().get(0)).orElseThrow();
        check(b.confirm(fresh,2).orElseThrow().products().orElseThrow().count()==2,"balance");
        check(b.confirm(fresh,2).isEmpty(),"repeated ack");
    }

    /** 增量编辑和读档时的全图编译必须给出相同的机械分量与后续运动。 */
    private static void edits() throws IOException {
        var rng = new java.util.Random(38031);
        Workshop w = new Workshop();
        Part[] options = {null,Part.gear(X,40),Part.gear(X,20),Part.gear(X,60),
                Part.motor(X,3,2000),Part.shaft(X),Part.flywheel(X,20),Part.belt(X,.2),
                Part.belt(X,.4),Part.shaft(Y),Part.frame(),Part.bearing(X)};
        for (int step=0; step<80; step++) {
            for (int i=0; i<6; i++) {
                Pos p = new Pos(rng.nextInt(6),rng.nextInt(4),rng.nextInt(3));
                Part part = options[rng.nextInt(options.length)];
                if (part==null) w.remove(p); else w.place(p,part);
            }
            w.commit();
            Workshop copy = Workshop.restore(w.snapshot());
            w.tick();
            copy.tick();
            same(w,copy);
        }
    }

    // Written by 525df5c: X belt of radius 0.25 at ROOT, feed a short plate towards +Z.
    // v1 stored only dimensions. Neither migration nor a second save may infer an offcut.
    private static void legacyStock() throws IOException {
        Workshop w=Workshop.load(Path.of("engine/mechanics/src/test/resources/alpha16-belt.bin"));
        Workpiece expected=Workpiece.steel(.1,.020,.080,1050);
        check(w.read(ENTRY).orElseThrow().piece().orElseThrow().equals(expected),"legacy dimensions or origin");
        check(Workshop.restore(w.snapshot()).extract(ENTRY).orElseThrow().equals(expected),"migrated stock");
    }

    static void run() throws IOException {
        legacyStock();
        resume();
        blocked();
        handoff();
        edits();
        System.out.println("PASS save/load, 120 identical ticks, corruption, blocked exit, refunds and stale offers");
    }
}
