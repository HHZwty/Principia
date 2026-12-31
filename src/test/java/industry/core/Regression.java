package industry.core;

import java.util.List;
import static industry.core.Axis.*;
import static industry.core.Scenes.*;
import static industry.core.Workshop.State.*;

public final class Regression {
    private static int passed;
    private Regression() {}
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }
    private static void near(double actual, double expected) {
        check(Math.abs(actual - expected) <= 1e-9 * Math.max(1, Math.abs(expected)),
                actual + " != " + expected);
    }
    private static void run(String name, Runnable test) {
        try {
            test.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (RuntimeException | AssertionError failure) {
            throw new AssertionError("FAIL " + name, failure);
        }
    }
    private static void feed(Workshop w, Lane lane, int sign, Workpiece piece) {
        check(w.feed(lane, sign, piece), "rejected at " + lane);
    }
    private static Workshop.Output only(Workshop w) {
        List<Workshop.Output> out = w.drainOutputs();
        check(out.size() == 1, "outputs: " + out);
        check(w.drainOutputs().isEmpty(), "second drain");
        return out.get(0);
    }
    private static void grade(Workshop.Output out) {
        check(out.reason() == Workshop.Reason.EXIT, "unexpected ejection");
        check(out.itemId().orElseThrow().equals("industry:steel_plate_20mm"), "grade");
        near(out.piece().mass(), STOCK.mass());
        near(out.piece().width(), .1);
        near(out.piece().length(), 1.25);
        near(out.piece().thickness(), .02);
    }
    private static void gears(Workshop w, int x, int lower) {
        w.place(new Pos(x,0,0), Part.gear(X, lower));
        w.place(new Pos(x,1,0), Part.gear(X, 80-lower));
    }
    private static Workshop gearing(int teeth) {
        Workshop w = new Workshop();
        gears(w, 0, teeth);
        w.place(ROOT.offset(X,-1), Part.motor(X, 12, 1000));
        w.tick();
        return w;
    }
    private static double dip(boolean wheel) {
        Workshop w = mill();
        if (wheel) w.place(ROOT.offset(X,2), Part.flywheel(X,3000));
        advance(w, 300);
        double idle = w.speed(ROOT);
        feed(w, ENTRY, 1, STOCK);
        w.tick();
        double drop = idle - w.speed(ROOT);
        check(drop > 0, "no speed drop");
        advance(w, 300);
        grade(only(w));
        near(w.speed(ROOT), idle);
        return drop;
    }
    private static void expectedState(Workshop w, int sign, Workpiece piece, Workshop.State expected) {
        feed(w, ENTRY, sign, piece);
        advance(w, 100);
        var r = w.read(ENTRY).orElseThrow();
        check(r.state() == expected, r.toString());
        near(r.progress(), 0);
        check(w.drainOutputs().isEmpty(), "unexpected output");
        check(w.extract(ENTRY).orElseThrow().equals(piece), "lost input");
        check(w.extract(ENTRY).isEmpty(), "duplicate input");
    }
    private static void twoPass() {
        Workshop w = new Workshop();
        rolls(w, ROOT, .4896, 3, 40000, false);
        rolls(w, ROOT.offset(Z,2), .49, 3, 40000, false);
        // 给中间皮带电机让出一个机架位置，轴承改由下方支撑。
        w.place(new Pos(-1,-1,2), Part.frame());
        w.place(new Pos(-1,0,1), Part.motor(X, 10, 2000));
        w.place(new Pos(0,0,1), Part.belt(X,.25));
        feed(w, ENTRY, 1, STOCK);
        boolean seen = false;
        for (int t=0; t<150; t++) {
            w.tick();
            var mid = w.read(ENTRY.next(1)).orElseThrow().piece();
            if (mid.isPresent()) {
                seen = true;
                near(mid.get().thickness(), .0208);
                near(mid.get().mass(), STOCK.mass());
                check(ProductCatalog.defaults().classify(mid.get()).isEmpty(), "premature grade");
            }
        }
        check(seen, "bypassed belt");
        var out = only(w);
        grade(out);
        check(out.location().pos().z() == 3, "wrong exit");
    }
    private static void contested() {
        Workshop w = new Workshop();
        for (int sign : new int[]{-1,1}) {
            rolls(w, ROOT.offset(Z,sign), .49, -3*sign, 40000, false);
        }
        w.place(ROOT, Part.belt(X,.2));
        for (int sign : new int[]{-1,1}) feed(w, ENTRY.next(sign), -sign, STOCK);
        advance(w, 100);
        check(w.read(ENTRY).orElseThrow().state() == STALLED, "unpowered belt");
        check(w.read(ENTRY.next(-1)).orElseThrow().state() == EMPTY, "winner");
        check(w.read(ENTRY.next(1)).orElseThrow().state() == OUTPUT_BLOCKED, "loser");
        near(w.extract(ENTRY).orElseThrow().mass(), STOCK.mass());
        w.tick();
        near(w.extract(ENTRY).orElseThrow().mass(), STOCK.mass());
        advance(w, 20);
        check(w.drainOutputs().isEmpty() && w.lanes().stream()
                .allMatch(l -> w.read(l).orElseThrow().piece().isEmpty()), "phantom batch");
    }
    public static void main(String[] args) throws java.io.IOException {
        for (int teeth : new int[]{40,20}) run("ratio-" + teeth, () -> {
            Workshop w = gearing(teeth);
            check(w.speed(ROOT) > 0, "no drive");
            near(w.speed(ROOT.offset(Y,1)), -w.speed(ROOT)*teeth/(80-teeth));
        });
        run("conflicting-loop", () -> {
            Workshop w = gearing(40);
            gears(w, 1, 20);
            w.commit();
            check(w.locked(ROOT), "incompatible ratios");
            near(w.speed(ROOT), 0);
            w.remove(new Pos(1,1,0));
            w.tick();
            check(!w.locked(ROOT) && w.speed(ROOT)>0, "did not unlock");
        });
        run("stall", () -> {
            Workshop w = new Workshop();
            rolls(w, ROOT,.49,3,10000,false);
            expectedState(w,1,STOCK,STALLED);
        });
        run("flywheel", () -> check(dip(true) < dip(false), "wheel did not buffer"));
        run("short-roll", () -> {
            Workshop w = mill();
            w.commit();
            check(w.nips().size()==1 && w.nips().get(0).width()==1, "single nip");
            check(!w.feed(ENTRY,1,Workpiece.steel(1.1,.025,1,1050)), "oversize");
        });
        run("offset-rolls", () -> {
            Workshop w = new Workshop();
            for (int y=0;y<2;y++) for(int x=y;x<y+3;x++)
                w.place(new Pos(x,y,0),Part.roll(X,.49,false));
            w.commit();
            var ns = w.nips();
            check(ns.size()==1 && ns.get(0).width()==2 && ns.get(0).overlapStart()==1, ns.toString());
        });
        run("support", () -> {
            Workshop w = mill();
            w.remove(new Pos(-1,0,-1));
            expectedState(w,1,STOCK,UNSUPPORTED);
        });
        run("wrong-way", () -> expectedState(mill(),-1,STOCK,WRONG_DIRECTION));
        run("reverse", () -> {
            Workshop w = new Workshop();
            rolls(w,ROOT,.49,-3,40000,false);
            feed(w,ENTRY,-1,STOCK);
            advance(w,100);
            var out = only(w);
            grade(out);
            check(out.location().equals(ENTRY.next(-1)), "reverse exit");
        });
        Workpiece ore = Workpiece.ore(.1,.08,1);
        run("no-grip", () -> expectedState(mill(),1,ore,NO_GRIP));
        run("crush", () -> {
            Workshop w = new Workshop();
            rolls(w,ROOT,.49,3,150000,true);
            feed(w,ENTRY,1,ore);
            advance(w,150);
            var out = only(w);
            near(out.piece().mass(), ore.mass());
            check(out.itemId().orElseThrow().equals("industry:crushed_ore"), "ore grade");
        });
        run("two-pass", Regression::twoPass);
        run("tolerances", () -> {
            var catalog = ProductCatalog.defaults();
            for (double h : new double[]{.019499,.0195,.0205,.020501}) {
                var p = Workpiece.steel(.1,h,1.25,1050);
                check(catalog.classify(p).isPresent()==(h>=.0195 && h<=.0205), "h="+h);
            }
            check(catalog.classify(Workpiece.steel(.1,.02,1.25,1200)).isEmpty(), "hot");
            check(catalog.classify(Workpiece.ore(.1,.005,1)).orElseThrow()
                    .equals("industry:fine_ore"), "first rule wins");
        });
        run("backpressure", () -> {
            Workshop w = mill();
            Pos exit = ROOT.offset(Z,1);
            w.place(exit,Part.frame());
            feed(w,ENTRY,1,STOCK);
            advance(w,100);
            check(w.read(ENTRY).orElseThrow().state()==OUTPUT_BLOCKED, "not blocked");
            check(w.drainOutputs().isEmpty() && !w.feed(ENTRY,1,STOCK), "invalid transfer");
            w.remove(exit);
            w.tick();
            grade(only(w));
        });
        run("dismantle", () -> {
            Workshop w = mill();
            feed(w,ENTRY,1,STOCK);
            w.tick();
            w.remove(ROOT);
            var out = only(w);
            check(out.reason()==Workshop.Reason.DISMANTLED && out.piece().equals(STOCK)
                    && out.itemId().isEmpty(), "refund");
            advance(w,100);
            check(w.drainOutputs().isEmpty(), "duplicate");
        });
        run("remote-edit", () -> {
            Workshop w = mill();
            feed(w,ENTRY,1,STOCK);
            advance(w,10);
            var before = w.read(ENTRY);
            w.place(new Pos(444,0,1),Part.frame());
            w.commit();
            check(before.equals(w.read(ENTRY)), "lost progress");
            advance(w,100);
            grade(only(w));
        });
        run("contested", Regression::contested);
        run("repeatable-trace", () -> {
            String trace = Replay.trace(false);
            check(trace.equals(Replay.trace(false)), "replay mismatch");
            check(trace.lines().anyMatch(s -> s.startsWith("51,") && s.contains(",EXIT,")), "exit tick");
            check(Replay.trace(true).lines().skip(1).allMatch(s -> s.contains(",STALLED,")), "stall trace");
        });
        System.out.println(passed + " cases passed");
        PortChecks.run();
        ProductChecks.run();
        LifecycleChecks.run();
        SaveChecks.run();
    }
}
