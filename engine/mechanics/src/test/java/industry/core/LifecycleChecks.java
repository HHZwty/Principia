package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import static industry.foundation.Axis.X;
import static industry.core.Scenes.*;

final class LifecycleChecks {
    private LifecycleChecks() {}
    static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static void split() {
        Workshop w = new Workshop();
        Pos join = ROOT.offset(X,1), wheel = ROOT.offset(X,2), remote = ROOT.offset(X,100);
        w.place(ROOT,Part.motor(X,10,500));
        w.place(join,Part.shaft(X));
        w.place(wheel,Part.flywheel(X,50));
        w.place(remote,Part.motor(X,3,200));
        advance(w,40);
        double speed = w.speed(wheel), angle = w.angle(wheel);
        double other = w.speed(remote);
        w.remove(join);
        check(w.speed(join)==speed && w.angle(wheel)==angle,"read committed edits");
        w.commit();
        check(w.speed(join)==0 && w.lastTouchedPositions()==3,"split scope");
        check(w.speed(remote)==other && w.angle(wheel)==angle,"continuity");
        advance(w,25);
        check(w.speed(wheel)<w.speed(ROOT),"separate freewheel");
        double momentum = 25*w.speed(ROOT)+50*w.speed(wheel);
        angle = w.angle(wheel);
        w.place(join,Part.shaft(X));
        w.commit();
        check(Math.abs(w.speed(wheel)-momentum/77)<1e-10,"merged angular momentum");
        check(w.angle(wheel)==angle && w.lastTouchedPositions()==3,"merge scope");
    }

    private static void reads() {
        Workshop w = mill();
        check(w.nips().isEmpty() && w.read(ENTRY).isEmpty(),"query triggered compilation");
        w.commit();
        check(w.feed(ENTRY,1,STOCK),"feed");
        w.tick();
        var original = w.read(ENTRY);
        w.remove(ROOT);
        check(w.pendingOutputs().isEmpty() && w.read(ENTRY).equals(original),"early dismantle");
        w.commit();
        check(w.pendingOutputs().size()==1 && w.read(ENTRY).isEmpty(),"missing dismantle");
        var refund = w.pendingOutputs().get(0);
        check(w.collect(refund,64).isEmpty() && w.reclaim(refund).orElseThrow().equals(STOCK),"refund");
        check(w.reclaim(refund).isEmpty(),"duplicate");
    }

    private static Diagnosis inspect(Workshop w, Workshop.State state) {
        var diagnosis = w.diagnose(ENTRY).orElseThrow();
        check(diagnosis.reading().state()==state && !diagnosis.action().isBlank(), diagnosis.toString());
        return diagnosis;
    }

    private static void diagnosis() {
        Workshop w = mill();
        w.commit();
        inspect(w,Workshop.State.EMPTY);
        check(w.feed(ENTRY,-1,STOCK),"reverse");
        inspect(w,Workshop.State.WAITING);
        w.tick();
        var reverse = inspect(w,Workshop.State.WRONG_DIRECTION);
        check(reverse.shafts().get(0).speed()*reverse.expectedFirstSign()<0,"wrong sign");
        w.extract(ENTRY);
        check(w.feed(ENTRY,1,Workpiece.ore(.1,.08,1)),"ore");
        w.tick();
        inspect(w,Workshop.State.NO_GRIP);
        w.extract(ENTRY);
        w.remove(new Pos(-1,0,-1));
        check(w.feed(ENTRY,1,STOCK),"support");
        w.tick();
        check(inspect(w,Workshop.State.UNSUPPORTED).missingSupports().equals(
                java.util.List.of(new Pos(-1,0,0))),"missing bearing side");

        w = new Workshop();
        rolls(w,ROOT,.5,3,40000,false);
        check(w.feed(ENTRY,1,STOCK),"closed");
        w.tick();
        check(inspect(w,Workshop.State.CLOSED_GAP).gapM()==0,"closed gap");
        w = new Workshop();
        rolls(w,ROOT,.49,3,10000,false);
        check(w.feed(ENTRY,1,STOCK),"stall");
        w.tick();
        var stalled = inspect(w,Workshop.State.STALLED);
        var shaft = stalled.shafts().get(0);
        check(shaft.signedStartingTorque()==10000 && shaft.deficit(stalled.expectedFirstSign())>4000,
                "missing reflected load");
        System.out.printf(java.util.Locale.ROOT,"Stall: need %.2f Nm, available %.2f Nm, short %.2f Nm%n",
                shaft.requiredTorque(),shaft.signedStartingTorque(),shaft.deficit(stalled.expectedFirstSign()));
        w.place(ROOT.offset(X,-3),Part.motor(X,3,40000));
        w.place(ENTRY.next(1).pos(),Part.frame());
        w.tick();
        inspect(w,Workshop.State.MOVING);
        advance(w,80);
        check(inspect(w,Workshop.State.OUTPUT_BLOCKED).blockedOutlet().orElseThrow()
                .equals(ENTRY.next(1)),"blocked location");
    }

    static void run() {
        split();
        reads();
        diagnosis();
        System.out.println("PASS edit barriers, split and merge, phase continuity and all station states");
    }
}
