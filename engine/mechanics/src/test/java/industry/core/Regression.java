package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.util.List;
import static industry.foundation.Axis.*;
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
    private static Workshop rotary(boolean fast,double rpmFactor) {
        Workshop w=mill();
        w.place(ROOT,Part.shearFeed(X));
        w.place(ROOT.offset(Y,1),Part.knifeRotor(X));
        if (fast) {
            w.place(ROOT.offset(X,-2),Part.fineGear(X,60));
            w.place(ROOT.offset(X,-2).offset(Y,1),Part.fineGear(X,30));
        }
        w.place(ROOT.offset(X,-3),Part.motor(X,3*rpmFactor,40000));
        w.commit();
        return w;
    }
    private static Workshop reload(Workshop w) {
        try { return Workshop.restore(w.snapshot()); }
        catch (java.io.IOException ex) { throw new AssertionError(ex); }
    }
    private static void chunkPause() {
        // X = -32..31, including both sides of zero. The motor and mill are three seams apart.
        Workshop w = new Workshop();
        Pos roll = new Pos(30, 0, 4), motor = new Pos(-32, 0, 4);
        Lane lane = new Lane(roll, Z);
        rolls(w, roll, .49, 3, 40000, false);
        for (int x = -31; x <= 27; x++) w.place(new Pos(x, 0, 4), Part.shaft(X));
        w.place(motor, Part.motor(X, 3, 40000));
        var loaded = new java.util.HashSet<>(List.of(-2, -1, 0, 1));
        Workshop.ChunkAvailability view = (x, z) -> z == 0 && loaded.contains(x);
        for (int i = 0; i < 300; i++) check(w.tickIfLoaded(view), "loaded seam blocked");
        check(w.speed(roll) > 0, "motor did not reach remote roll");
        near(w.speed(motor), w.speed(roll));
        feed(w, lane, 1, STOCK);
        check(w.tickIfLoaded(view), "bite");
        double progress = w.read(lane).orElseThrow().progress();
        check(progress > 0 && progress < 1, "no live batch");
        try {
            byte[] frozen = w.snapshot();
            Workshop reference = Workshop.restore(frozen);
            loaded.remove(-1);
            for (int i = 0; i < 100; i++) check(!w.tickIfLoaded(view), "partial tick");
            check(java.util.Arrays.equals(frozen, w.snapshot()), "paused state changed");
            w = Workshop.restore(frozen);
            loaded.remove(0);
            loaded.add(-1);
            check(!w.tickIfLoaded(view), "resumed before last chunk");
            loaded.add(0);
            check(w.tickIfLoaded(view), "failed to resume");
            reference.tick();
            check(java.util.Arrays.equals(reference.snapshot(), w.snapshot()), "offline catch-up");
        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
        for (int i = 0; i < 300; i++) check(w.tickIfLoaded(view), "unexpected pause");
        grade(only(w));
        w.place(new Pos(32, 0, 4), Part.shaft(X));
        check(!w.tickIfLoaded(view), "new chunk omitted");
        loaded.add(2);
        check(w.tickIfLoaded(view), "new chunk unavailable");
        loaded.remove(2);
        check(!w.tickIfLoaded(view), "stale footprint after edit");
    }

    public static void main(String[] args) throws java.io.IOException {
        run("four-chunk mill freeze, restore and single delivery", Regression::chunkPause);
        run("rotary-shear ratio, throughput and volume", () -> {
            for (boolean fast:new boolean[]{false,true}) {
                long last=0;
                for (double factor:new double[]{1,2}) {
                    Workshop w=rotary(fast,factor);
                    check(w.rotaryShear(ENTRY).assembled() && !w.setCutLengthMm(ENTRY,250),"fake stop");
                    check(!w.feed(ENTRY,1,STOCK),"thick billet");
                    feed(w,ENTRY,1,STOCK.reducedTo(.02));
                    w.tickInterlocked();
                    near(w.observe(ROOT).orElseThrow().shaft().requiredTorque(),fast?24000:12000);
                    near(w.rotaryShear(ENTRY).pitchMm(),fast?250:500);
                    while (w.batchDirection(ENTRY)!=0 && w.ticks()<400) w.tickInterlocked();
                    var out=w.drainOutputs();
                    check(out.size()==(fast?5:3),"wrong count "+out);
                    for (int i=0;i<out.size();i++) near(out.get(i).piece().length(),fast || i==2?.25:.5);
                    near(out.stream().mapToDouble(o->o.piece().mass()).sum(),STOCK.mass());
                    if (last!=0) check(Math.abs(2*w.ticks()-last)<6,"whole machine speed did not double throughput");
                    last=w.ticks();
                }
            }
        });
        run("rotary-shear independent shafts and ratio change within a turn", () -> {
            Workshop w=rotary(false,1);
            Pos bottom=ROOT.offset(X,-2), top=bottom.offset(Y,1);
            w.remove(bottom.offset(X,-1));
            w.place(bottom,Part.motor(X,3,40000));
            w.place(top,Part.motor(X,-3,40000));
            feed(w,ENTRY,1,STOCK.reducedTo(.0165));
            advance(w,20);
            double progress=w.read(ENTRY).orElseThrow().progress();
            check(progress>0 && progress<1,"no partial turn");
            w.place(top,Part.motor(X,-6,40000));
            w=reload(w);
            advance(w,220);
            var out=w.drainOutputs();
            double first=out.get(0).piece().length();
            check(first>.25 && first<.50,"last RPM retroactively changed the cut: "+first);
            int total=0;
            for(var o:out) {
                double units=o.piece().length()*165000;
                near(units,Math.rint(units));
                total+=(int)Math.round(units);
            }
            check(total==250000,"nonstandard gauge loss");
        });
        run("rotary-shear line holds stock upstream until the knife runs in opposition", () -> {
            Workshop w=rotary(false,1);
            Pos bottom=ROOT.offset(X,-2), top=bottom.offset(Y,1);
            w.remove(bottom.offset(X,-1));
            w.place(bottom,Part.motor(X,3,40000));
            w.place(top,Part.motor(X,3,40000));
            w.place(ROOT.offset(X,1).offset(Y,-1),Part.frame());
            for(int side:new int[]{-1,1}) {
                Pos p=ENTRY.next(side).pos();
                w.place(p,Part.belt(X,.25));
                w.place(p.offset(X,1),Part.motor(X,4,40000));
            }
            w.commit();
            check(w.rotaryShear(ENTRY).assembled(),"missing support");
            feed(w,ENTRY.next(-1),1,STOCK.reducedTo(.02));
            advance(w,60);
            check(w.read(ENTRY.next(-1)).orElseThrow().state()==OUTPUT_BLOCKED && w.batchDirection(ENTRY)==0,"unsafe handoff");
            w.place(top,Part.motor(X,-3,40000));
            advance(w,350);
            var out=w.drainOutputs();
            // Equal motor setpoints do not impose 1:1. Only the independent knife
            // motor bears the 12 kN·m shear load, so it settles near 70% speed.
            check(out.size()==2,"belt line lost cuts: "+out);
            check(Math.abs(out.get(0).piece().length()-.5/.7)<.001,"ignored independent shaft load");
            for(var o:out) check(o.location().equals(ENTRY.next(1).next(1)),"bypassed exit belt");
            near(out.stream().mapToDouble(o->o.piece().mass()).sum(),STOCK.mass());
        });
        run("rotary-shear console holds two independent shafts and preserves the stroke", () -> {
            Workshop w=rotary(false,1);
            Pos bottom=ROOT.offset(X,-2), blade=ROOT.offset(Y,1);
            w.remove(bottom.offset(X,-1));
            w.place(bottom,Part.motor(X,3,40000));
            w.place(bottom.offset(Y,1),Part.motor(X,-3,40000));
            feed(w,ENTRY,1,STOCK.reducedTo(.02));
            advance(w,20);
            double phase=w.read(ENTRY).orElseThrow().progress();
            check(phase>0 && phase<1,"expected partial stroke");
            for(int i=0;i<90;i++) w.tickInterlocked(java.util.Set.of(ENTRY),java.util.Set.of());
            near(w.speed(ROOT),0); near(w.speed(blade),0);
            near(w.read(ENTRY).orElseThrow().progress(),phase);
            check(w.pendingOutputs().isEmpty(),"cut while braked");
            advance(w,250);
            near(w.drainOutputs().stream().mapToDouble(o->o.piece().mass()).sum(),STOCK.mass());
        });
        run("rotary-shear blocked, unpowered and dismantled", () -> {
            Workshop w=rotary(true,1);
            Pos exit=ROOT.offset(Z,1), gear=ROOT.offset(X,-2), blade=ROOT.offset(Y,1);
            w.place(exit,Part.frame());
            var piece=STOCK.reducedTo(.02);
            feed(w,ENTRY,1,piece);
            advance(w,100);
            check(w.read(ENTRY).orElseThrow().state()==OUTPUT_BLOCKED,"no jam");
            w.place(gear,Part.gear(X,60));
            w.remove(exit);
            w=reload(w);
            w.tickInterlocked();
            near(w.speed(ROOT),0); near(w.speed(blade),0);
            check(w.pendingOutputs().isEmpty() && w.read(ENTRY).orElseThrow().piece().orElseThrow().equals(piece),"mixed pitch or phantom cut");
            w.place(gear,Part.gear(X,40));
            w.place(gear.offset(Y,1),Part.gear(X,40));
            w.tickInterlocked();
            near(only(w).piece().length(),.25); // Changing gears cannot move the pending cut.
            w.remove(ROOT.offset(X,1).offset(Z,-1));
            w.tickInterlocked();
            near(w.speed(ROOT),0); near(w.speed(blade),0);
            check(!w.feed(ENTRY,1,piece),"missing support accepted stock");
            w.remove(ROOT); w.tickInterlocked();
            var refund=only(w);
            check(refund.reason()==Workshop.Reason.DISMANTLED,"bad reason");
            near(refund.piece().length(),1);
        });
        run("rotary-shear stall, direction and power loss", () -> {
            Workshop w=rotary(true,1);
            Pos motor=ROOT.offset(X,-3);
            var piece=STOCK.reducedTo(.02);
            w.place(motor,Part.motor(X,3,10000));
            feed(w,ENTRY,1,piece);
            advance(w,80);
            check(w.read(ENTRY).orElseThrow().state()==STALLED,"no reflected load");
            w.place(motor,Part.motor(X,3,40000));
            advance(w,15);
            double progress=w.read(ENTRY).orElseThrow().progress();
            check(progress>0,"no movement");
            w.remove(motor);
            w=reload(w);
            advance(w,80);
            near(w.read(ENTRY).orElseThrow().progress(),progress);
            w.place(motor,Part.motor(X,3,40000));
            advance(w,350);
            var out=w.drainOutputs();
            check(out.size()==5,"power cycle: "+out);
            for(var o:out) near(o.piece().length(),.25);
            feed(w,ENTRY,-1,piece);
            advance(w,80);
            check(w.read(ENTRY).orElseThrow().state()==WRONG_DIRECTION && w.extract(ENTRY).orElseThrow().equals(piece),"reverse recovery");
        });
        run("boundary brake isolates one drive and resumes after save", () -> {
            Workshop w=new Workshop();
            Pos motor=ROOT.offset(X,-1), adjacent=ROOT.offset(Z,8), cause=ROOT.offset(Z,1);
            w.place(ROOT,Part.belt(X,.25));
            w.place(motor,Part.motor(X,3,40000));
            w.place(adjacent,Part.motor(X,3,40000));
            feed(w,ENTRY,1,STOCK);
            advance(w,5);
            double phase=w.angle(ROOT), progress=w.read(ENTRY).orElseThrow().progress();
            for (int attempt=0;attempt<2;attempt++) {
                w.setInterlocks(java.util.Map.of(motor,cause));
                check(cause.equals(w.holdCause(ROOT)) && w.holdCause(adjacent)==null,"wrong extent");
                for (int i=0;i<60;i++) w.tickInterlocked();
                near(w.angle(ROOT),phase);
                near(w.speed(ROOT),0);
                near(w.read(ENTRY).orElseThrow().progress(),progress);
                check(w.speed(adjacent)>0 && w.pendingOutputs().isEmpty(),"unrelated train or output");
                try { w=Workshop.restore(w.snapshot()); }
                catch(java.io.IOException e) { throw new AssertionError(e); }
                check(w.holdCause(ROOT)==null,"cached world availability persisted");
            }
            w.setInterlocks(java.util.Map.of());
            for (int i=0;i<80;i++) w.tickInterlocked();
            check(only(w).piece().equals(STOCK),"missing or altered boundary stock");
        });
        run("boundary brake protects blocked handoff and CVT ramp", () -> {
            Workshop w=new Workshop();
            Pos box=ROOT.offset(X,-1), cause=ROOT.offset(Z,1);
            w.place(ROOT,Part.belt(X,.25));
            w.place(box,Part.cvt(X,true));
            w.place(box.offset(X,-1),Part.motor(X,3,40000));
            feed(w,ENTRY,1,STOCK);
            for (int i=0;i<80;i++) w.tickInterlocked(java.util.Set.of(),java.util.Set.of(),(a,b,c,d,e)->false);
            check(w.read(ENTRY).orElseThrow().state()==OUTPUT_BLOCKED,"fixture not waiting");
            check(w.setCvtTarget(box,1.5),"ratio");
            w.setInterlocks(java.util.Map.of(ROOT,cause));
            w.tickInterlocked();
            near(w.partsView().get(box).cvt().ratio(),1);
            check(w.pendingOutputs().isEmpty() && w.extract(ENTRY).orElseThrow().equals(STOCK),"leaked exit");
            check(!w.feed(ENTRY,1,STOCK),"accepted input on held train");
            w.setInterlocks(java.util.Map.of());
            w.tickInterlocked();
            check(w.partsView().get(box).cvt().ratio()>1,"CVT did not resume");
        });
        run("stock geometry without axis changes", () -> {
            check(StockShape.classify(1000,2,200,10)==StockShape.FOIL,"foil boundary");
            check(StockShape.classify(1000,3,20000,10)==StockShape.STRIP,"strip boundary");
            check(StockShape.classify(30,1000,150,10)==StockShape.THIN_PLATE,"thin boundary");
            check(StockShape.classify(100,1000,500,10)==StockShape.PLATE,"medium boundary");
            check(StockShape.classify(200,1000,1000,10)==StockShape.THICK_PLATE,"thick boundary");
            check(StockShape.classify(100,10,20,1)==StockShape.FLAT_BAR,"flat boundary");
            check(StockShape.classify(100,20,20,1)==StockShape.BAR,"square bar");
            check(StockShape.classify(100,20,80,1)==StockShape.BLOCK,"compact block");
            check(StockShape.classify(100000,20000,3905,1000)==StockShape.PLATE,"fractional length");
        });
        run("remnant survives rolling, transport, dismantling and save", () -> {
            var cut=STOCK.reducedTo(.020).shear(.5).orElseThrow();
            check(!cut.head().remnant() && cut.tail().remnant(),"wrong cut origin");
            var reroll=cut.tail().reducedTo(.01);
            check(reroll.remnant() && !reroll.shear(.5).orElseThrow().head().remnant(),"recut origin");
            Workshop w=new Workshop();
            w.place(ROOT,Part.belt(X,.25));
            feed(w,ENTRY,1,reroll);
            try {
                w=Workshop.restore(w.snapshot());
                w.remove(ROOT);
                w=Workshop.restore(w.snapshot());
            } catch(java.io.IOException e) { throw new AssertionError(e); }
            check(only(w).piece().equals(reroll),"lost origin in refund");
        });
        run("mechanical-shear limits and load", () -> {
            Workshop w=new Workshop();
            w.place(ROOT,Part.shear(X));
            w.place(ROOT.offset(X,-1),Part.motor(X,3,10000));
            w.commit();
            check(w.cutLengthMm(ENTRY)==500 && !w.setCutLengthMm(ENTRY,300),"wrong stops");
            for (var bad:List.of(STOCK,Workpiece.ore(.1,.01,1),Workpiece.steel(.101,.01,1,1050),
                    Workpiece.steel(.1,.01,.499,1050)))
                check(!w.feed(ENTRY,1,bad),"accepted "+bad);
            var sheet=STOCK.reducedTo(.020);
            feed(w,ENTRY,1,sheet);
            check(!w.setCutLengthMm(ENTRY,250),"moved a loaded stop");
            advance(w,80);
            check(w.read(ENTRY).orElseThrow().state()==STALLED,"cut without sufficient torque");
            check(w.extract(ENTRY).orElseThrow().equals(sheet),"lost stalled sheet");
            check(w.setCutLengthMm(ENTRY,1000),"1000 mm stop");
            var exact=Workpiece.steel(.1,.02,1,1050);
            feed(w,ENTRY,1,exact);
            advance(w,100);
            check(only(w).piece().equals(exact),"exact length incurred cutting load");
        });
        run("mechanical-shear blocked offcut and reload", () -> {
            Workshop w=new Workshop();
            w.place(ROOT,Part.shear(X));
            w.place(ROOT.offset(X,-1),Part.motor(X,3,40000));
            var below=ROOT.offset(Y,-1);
            w.place(below,Part.frame());
            var sheet=STOCK.reducedTo(.020);
            feed(w,ENTRY,1,sheet);
            advance(w,120);
            var first=only(w).piece();
            near(first.length(),.5);
            check(w.read(ENTRY).orElseThrow().state()==OUTPUT_BLOCKED,"offcut escaped");
            try { w=Workshop.restore(w.snapshot()); }
            catch(java.io.IOException e) { throw new AssertionError(e); }
            near(w.read(ENTRY).orElseThrow().piece().orElseThrow().length(),.75);
            w.remove(below);
            w.tickInterlocked(java.util.Set.of(),java.util.Set.of(),(src,out,to,dir,p)->out.axis()==Y);
            check(w.pendingOutputs().isEmpty(),"leaked scrap through blocked front");
            advance(w,100);
            var out=w.drainOutputs();
            check(out.size()==2,"duplicate or missing output");
            near(out.get(0).piece().length(),.5);
            near(out.get(1).piece().length(),.25);
            check(!out.get(0).piece().remnant() && out.get(1).piece().remnant(),"wrong scrap identity");
            check(out.get(1).location().pos().equals(below),"wrong scrap port");
            near(first.mass()+out.get(0).piece().mass()+out.get(1).piece().mass(),sheet.mass());
        });
        run("mechanical-shear reverse feed and saved stop", () -> {
            Workshop w=new Workshop();
            w.place(ROOT,Part.shear(X));
            w.place(ROOT.offset(X,-1),Part.motor(X,-3,40000));
            check(w.setCutLengthMm(ENTRY,250),"250 mm stop");
            feed(w,ENTRY,-1,Workpiece.steel(.1,.01,.75,1050));
            advance(w,2);
            try { w=Workshop.restore(w.snapshot()); }
            catch(java.io.IOException e) { throw new AssertionError(e); }
            check(w.cutLengthMm(ENTRY)==250,"lost stop");
            advance(w,120);
            var out=w.drainOutputs();
            check(out.size()==3,"wrong count");
            for (var cut:out) {
                near(cut.piece().length(),.25);
                check(cut.location().pos().equals(ROOT.offset(Z,-1)),"wrong direction");
            }
        });
        run("shear-and-reroll", () -> {
            Workpiece sheet = STOCK.reducedTo(.0165).reducedTo(.010);
            near(sheet.length(), 2.5);
            for (double at : new double[]{0,-1,sheet.length(),3,Double.NaN,Double.POSITIVE_INFINITY})
                check(sheet.shear(at).isEmpty(), "bad cut accepted");
            check(Workpiece.ore(.1,.01,1).shear(.5).isEmpty(), "cut loose ore");
            Workpiece tail = sheet;
            for (double at : new double[]{.2,.5,.5,.5,.5}) {
                var cut = tail.shear(at).orElseThrow();
                near(cut.head().length(), at);
                near(cut.head().mass()+cut.tail().mass(), tail.mass());
                check(cut.head().material()==sheet.material() && cut.tail().temperatureC()==sheet.temperatureC(), "state lost");
                tail = cut.tail();
            }
            near(tail.mass(), 2.355);
            near(tail.reducedTo(.005).length(), .6);
        });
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
        run("control-and-reroll", () -> {
            Workshop w = mill();
            check(w.setGapM(ENTRY,.0165),"gap");
            near(w.forecast(ENTRY,STOCK).orElseThrow().requiredTorque(),6e6*.0085*(.49-.0085/4));
            check(w.read(ENTRY).orElseThrow().piece().isEmpty(),"preview consumed input");
            feed(w,ENTRY,1,STOCK);
            for(int i=0;i<5;i++) w.tickInterlocked();
            double progress=w.read(ENTRY).orElseThrow().progress();
            w.tickInterlocked(java.util.Set.of(ENTRY),java.util.Set.of());
            near(w.speed(ROOT),0); near(w.read(ENTRY).orElseThrow().progress(),progress);
            for(int i=0;i<100;i++) w.tickInterlocked();
            Workpiece plate=only(w).piece(); near(plate.thickness(),.0165); near(plate.mass(),STOCK.mass());
            check(w.setGapM(ENTRY,.010),"second gap");
            w.tickInterlocked(java.util.Set.of(ENTRY),java.util.Set.of());
            feed(w,ENTRY,-1,plate);
            for(int i=0;i<100;i++) w.tickInterlocked(java.util.Set.of(),java.util.Set.of(ENTRY));
            var out=only(w);
            check(out.location().equals(ENTRY.next(-1)) && w.speed(ROOT)<0,"reverse transport");
            near(out.piece().length(),2.5); near(out.piece().mass(),STOCK.mass());
        });
        run("load-bench", () -> {
            for(int sign:new int[]{1,-1}) {
                var w=new Workshop();
                Pos end=ROOT.offset(X,1);
                w.place(ROOT,Part.motor(X,sign*3,40000));
                w.place(end,Part.loadBench(X,0));
                for(int i=0;i<20;i++) w.tickInterlocked();
                double idle=sign*w.speed(end);
                w.place(end,Part.loadBench(X,20000));
                w.commit();
                check(w.lastTouchedPositions()==0 && w.hasBench(),"load rebuilt drive");
                near(sign*w.speed(end),idle);
                for(int i=0;i<20;i++) w.tickInterlocked();
                var loaded=w.observe(end).orElseThrow();
                check(sign*w.speed(end)>0 && sign*w.speed(end)<idle,"resistance direction");
                near(loaded.loadWatts(),20000*Math.abs(w.speed(end)));
                w.place(end,Part.loadBench(X,60000));
                for(int i=0;i<20;i++) w.tickInterlocked();
                w=reload(w);
                w.tickInterlocked();
                near(w.speed(end),0);
                near(w.observe(end).orElseThrow().shaft().requiredTorque(),60000);
                near(w.observe(end).orElseThrow().loadWatts(),0);
                w.remove(end); w.tickInterlocked();
                check(!w.hasBench() && sign*w.speed(ROOT)>0,"phantom brake");
            }
        });
        run("train-observer", () -> {
            Workshop w=mill(); w.commit();
            Pos motor=ROOT.offset(X,-3),gear=ROOT.offset(X,-2);
            check(w.observe(ROOT.offset(X,1).offset(Z,-1)).isEmpty(),"frame is not a rotor");
            for (int i=0;i<20;i++) w.tickInterlocked();
            feed(w,ENTRY,1,STOCK);
            var t=w.observe(gear).orElseThrow();
            near(t.shaft().requiredTorque(),6e6*.005*(.49-.005/4));
            near(t.loadWatts(),Math.abs(w.speed(motor))*t.shaft().requiredTorque());
            near(w.observe(ROOT.offset(Y,1)).orElseThrow().loadWatts(),t.loadWatts());
            double energy=0,loss=0;
            for (var e:w.partsView().entrySet()) {
                double v=w.speed(e.getKey());
                energy+=.5*e.getValue().inertia()*v*v; loss+=e.getValue().drag()*v*v;
            }
            var shifted=t.output(new Cvt(true,2,2,false));
            near(shifted.shaft().requiredTorque(),t.shaft().requiredTorque()/2);
            near(shifted.shaft().requiredTorque()*Math.abs(shifted.shaft().speed()),t.loadWatts());
            near(shifted.loadWatts(),t.loadWatts());
            near(t.energyJ(),energy); near(t.lossWatts(),loss);
            check(w.ticks()==20 && w.read(ENTRY).orElseThrow().progress()==0,"observation mutated mill");
            w.tickInterlocked(java.util.Set.of(ENTRY),java.util.Set.of());
            near(w.observe(motor).orElseThrow().loadWatts(),0);
        });
        run("three-high-return", () -> {
            for (int driveRow : new int[]{0,1,2}) {
                Workshop w=mill();
                Pos top=ROOT.offset(Y,2);
                w.place(top,Part.roll(X,.49,false));
                for (int x:new int[]{-1,1}) {
                    w.place(top.offset(X,x),Part.bearing(X));
                    w.place(top.offset(X,x).offset(Z,-1),Part.frame());
                }
                w.place(top.offset(X,-2),Part.gear(X,40));
                w.remove(ROOT.offset(X,-3));
                w.place(ROOT.offset(X,-3).offset(Y,driveRow),Part.motor(X,3,60000));
                w.commit();
                check(w.nips().size()==2,"missing nip");
                Nip low=w.nips().get(0), high=w.nips().get(1);
                int sign=driveRow==1 ? -1 : 1;
                check(w.sameTrain(low,high) && w.sharedDrive(low),"not shared");
                check(w.speed(ROOT)==0 && w.forwardFeedSign(low)==sign && w.forwardFeedSign(high)==-sign,"flow at rest");
                feed(w,Lane.of(low),sign,STOCK);
                feed(w,Lane.of(high),-sign,STOCK);
                near(w.diagnose(ENTRY).orElseThrow().shafts().get(0).requiredTorque(),2*6e6*.005*(.49-.005/4));
                for (int t=0;t<100;t++) w.tickInterlocked();
                var out=w.drainOutputs();
                check(out.size()==2,"two simultaneous passes");
                check(out.stream().anyMatch(o->o.location().equals(ENTRY.next(sign))),"lower exit");
                check(out.stream().anyMatch(o->o.location().equals(Lane.of(high).next(-sign))),"upper exit");
                out.forEach(Regression::grade);
                w.remove(top.offset(X,-2)); w.commit();
                check(w.forwardFeedSign(high)==0 && w.forwardFeedSign(low)==(driveRow==2 ? 0 : sign),"disconnected gear");
                if (driveRow==2) {
                    w.remove(top.offset(X,-3));
                    w.place(ROOT.offset(X,-3),Part.motor(X,3,60000));
                }
                w.place(top.offset(X,-2),Part.motor(X,-3*sign,40000)); w.commit();
                check(w.powered(top) && w.powered(ROOT.offset(Y,1)) && w.forwardFeedSign(high)==0,"same-direction rolls");
            }
        });
        run("train-governor", () -> {
            Workshop w=new Workshop();
            w.place(ROOT,Part.motor(X,3,60000));
            for(int i=0;i<2;i++) {
                w.place(new Pos(i+1,i,0),Part.gear(X,60));
                w.place(new Pos(i+1,i+1,0),Part.gear(X,20));
            }
            Pos wheel=new Pos(3,2,0);
            w.place(wheel,Part.flywheel(X,1500));
            for(int i=0;i<500;i++) w.tickInterlocked();
            var rating=w.rating(ROOT).orElseThrow();
            check(rating.governed() && rating.limitingPart().equals(wheel),"wrong weakest member");
            near(rating.loadFraction(),0); near(rating.speedFraction(),1);
            near(w.speed(wheel),10/.45); near(w.speed(ROOT),10/.45/9);
            w.remove(wheel);
            for(int i=0;i<100;i++) w.tickInterlocked();
            check(!w.rating(ROOT).orElseThrow().governed() && w.speed(ROOT)>2.9,"stale brake");
            Workshop loaded=mill(); loaded.place(new Pos(-3,0,0),Part.motor(X,3,10000));
            feed(loaded,ENTRY,1,STOCK); loaded.tickInterlocked();
            check(loaded.rating(ROOT).orElseThrow().loadFraction()>1 && loaded.speed(ROOT)==0,"stall warning");
            loaded.extract(ENTRY); loaded.tickInterlocked();
            near(loaded.rating(ROOT).orElseThrow().loadFraction(),0);
        });
        run("four-faces", () -> {
            Workshop w=new Workshop();
            for (Pos p:List.of(ROOT,ROOT.offset(Y,1),ROOT.offset(Y,-1),ROOT.offset(Z,1),ROOT.offset(Z,-1))) {
                w.place(p,Part.roll(X,.49,false));
                w.place(p.offset(X,-2),Part.gear(X,40));
                for (int end:new int[]{-1,1}) {
                    w.place(p.offset(X,end),Part.bearing(X));
                    if (!p.equals(ROOT)) w.place(new Pos(end,2*p.y(),2*p.z()),Part.frame());
                }
            }
            w.place(ROOT.offset(X,-3),Part.motor(X,3,100000)); w.commit();
            check(w.nips().size()==4,"missing face");
            var exits=new java.util.HashSet<Pos>();
            for (Nip n:w.nips()) {
                check(n.a().supported() && n.b().supported(),"unbraced");
                Lane lane=Lane.of(n); int sign=w.forwardFeedSign(n);
                Pos out=w.port(lane,sign).pos();
                check(Math.abs(out.y())==1 && Math.abs(out.z())==1 && exits.add(out),"crossing exit");
                feed(w,lane,sign,STOCK);
            }
            for(int i=0;i<100;i++) w.tickInterlocked();
            for (var o:w.drainOutputs()) { grade(o); check(exits.remove(o.location().pos()),"duplicate"); }
            check(exits.isEmpty(),"lost plate");
            for (Nip n:w.nips()) feed(w,Lane.of(n),w.forwardFeedSign(n),STOCK);
            w.remove(ROOT);w.commit();
            check(w.drainOutputs().size()==4 && w.lanes().isEmpty(),"cross refund");
        });
        run("belt-orientation", () -> {
            Workshop w=new Workshop();
            w.place(ROOT,Part.belt(X,.25));
            w.place(ROOT.offset(Z,1),Part.roll(Y,.49,false));
            w.place(ROOT.offset(Z,1).offset(X,1),Part.roll(Y,.49,false));
            w.commit();
            check(w.nips().size()==1 && w.receiver(new Lane(ROOT,Z),1)==null
                    && w.receiver(Lane.of(w.nips().get(0)),-1)==null,"upright strip turned by a flat belt");
        });
        run("shared-exit", () -> {
            Workshop w=new Workshop();
            for(int sign:new int[]{1,-1}) rolls(w,ROOT.offset(Z,sign),.49,-3*sign,40000,false);
            for(int sign:new int[]{1,-1}) feed(w,ENTRY.next(sign),-sign,STOCK);
            for(int i=0;i<100;i++) w.tickInterlocked(java.util.Set.of(),java.util.Set.of(),(a,b,d,s,p)->false);
            check(w.pendingOutputs().isEmpty(),"through wall");
            w.tick(); grade(only(w)); w.tick(); grade(only(w));
        });
        run("contested", Regression::contested);
        run("repeatable-trace", () -> {
            String trace = Replay.trace(false);
            check(trace.equals(Replay.trace(false)), "replay mismatch");
            check(trace.lines().anyMatch(s -> s.startsWith("51,") && s.contains(",EXIT,")), "exit tick");
            check(Replay.trace(true).lines().skip(1).allMatch(s -> s.contains(",STALLED,")), "stall trace");
        });
        System.out.println(passed + " cases passed");
        StripChecks.run();
        PortChecks.run();
        ProductChecks.run();
        LifecycleChecks.run();
        SaveChecks.run();
    }
}
