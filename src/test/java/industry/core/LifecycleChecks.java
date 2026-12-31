package industry.core;

import static industry.core.Axis.X;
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

    static void run() {
        split();
        reads();
        System.out.println("PASS edit barriers, split and merge, phase continuity");
    }
}
