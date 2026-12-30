package industry.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static industry.core.Axis.*;
import static industry.core.Port.*;
import static industry.core.Scenes.*;

final class PortChecks {
    private PortChecks() {}
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static IndustrialModule constant(Port port) {
        return (axis, sign, domain) -> port;
    }

    private static Connection link(IndustrialModule from, IndustrialModule to, Axis normal, Domain domain) {
        return Connection.between(ROOT, from, ROOT.offset(normal,1), to, domain).orElse(null);
    }

    private static void geometry() {
        var shaft = Part.shaft(X);
        check(link(shaft,shaft,X,Domain.ROTATION) instanceof Connection.Drive d && d.ratio()==1, "axle");
        check(link(shaft,shaft,Y,Domain.ROTATION)==null, "side contact");
        check(link(shaft,Part.shaft(Y),X,Domain.ROTATION)==null, "crossed shaft");
        check(link(shaft,shaft,X,Domain.MATERIAL)==null, "wrong domain");
        check(link(Part.gear(X,20),Part.gear(X,40),Y,Domain.ROTATION)==null, "pitch sum");
        check(link(Part.gear(X,20),Part.belt(X,.2),Z,Domain.ROTATION)==null, "gear/belt");
        check(link(Part.belt(X,.2),Part.belt(X,.4),Z,Domain.ROTATION)
                instanceof Connection.Drive d && d.ratio()==.5, "belt velocity");
        check(Connection.between(ROOT,shaft,new Pos(1,1,0),shaft,Domain.ROTATION).isEmpty(), "diagonal");
        check(Connection.between(ROOT,shaft,new Pos(2,0,0),shaft,Domain.ROTATION).isEmpty(), "distance");
        check(Connection.between(new Pos(Integer.MIN_VALUE,0,0),shaft,
                new Pos(Integer.MAX_VALUE,0,0),shaft,Domain.ROTATION).isEmpty(), "overflow");
    }

    private static void ports() {
        IndustrialModule out = (a,s,d) -> s==1 ? new Material(2,Direction.OUT) : null;
        IndustrialModule in = (a,s,d) -> s==-1 ? new Material(.25,Direction.IN) : null;
        check(link(out,in,Z,Domain.MATERIAL) instanceof Connection.Passage p && p.widthM()==.25, "opening");
        check(link(in,out,Z,Domain.MATERIAL)==null, "wrong direction");
        check(link(out,in,Z,Domain.SIGNAL)==null, "wrong type reported by extension");
        var sink = constant(new Signal(Quantity.TORQUE,Direction.IN,2));
        check(link(Part.shaft(X),sink,X,Domain.SIGNAL)==null, "torque vs speed");
        check(link(sink,sink,X,Domain.SIGNAL)==null, "two sinks");
        check(link(out,constant(new Material(.25,Direction.OUT)),X,Domain.MATERIAL)==null,"two sources");
        boolean rejected = false;
        try { new Signal(Quantity.ANGULAR_SPEED,Direction.IN,0); }
        catch (IllegalArgumentException ex) { rejected=true; }
        check(rejected,"zero period");
    }

    private static void signal() {
        Workshop w = mill();
        Workshop control = mill();
        var probe = w.watchSpeed(ROOT,ROOT.offset(X,-1),3);
        var wrong = w.watchSpeed(ROOT,ROOT.offset(Y,1),1);
        check(probe.connected() && !wrong.connected() && probe.latest().isEmpty(),"mount");
        for (int i=1;i<=8;i++) {
            if (i==3) w.place(new Pos(10,10,10),Part.frame());
            w.tick();
            control.tick();
            check(control.speed(ROOT)==w.speed(ROOT),"probe changed physics");
            var value = probe.latest().orElseThrow();
            check(value.tick()==i-(i-1)%3,"sample cadence");
            if (value.tick()==i) check(value.radiansPerSecond()==w.speed(ROOT),"sample value");
        }
        w.remove(ROOT);
        w.tick();
        check(!probe.connected() && probe.latest().isEmpty(),"stale signal");
        w.place(ROOT,Part.roll(X,.49,false));
        w.tick();
        check(probe.latest().orElseThrow().tick()==10,"reconnect");
        w.detach(probe);
        w.tick();
        check(probe.latest().isEmpty() && !probe.connected(),"detach");
    }

    private static void reroute() {
        Workshop w = mill();
        Pos next = ROOT.offset(Z,1);
        check(w.feed(ENTRY,1,STOCK),"feed");
        advance(w,5);
        w.place(next,Part.belt(X,.25));
        advance(w,80);
        check(w.read(ENTRY.next(1)).orElseThrow().state()==Workshop.State.STALLED,
                "material missed newly installed belt");
        check(w.drainOutputs().isEmpty(),"escaped");
        w.remove(next);
        var out = w.drainOutputs();
        check(out.size()==1 && out.get(0).reason()==Workshop.Reason.DISMANTLED,"stale receiver");
        check(w.feed(ENTRY,1,STOCK),"second feed");
        advance(w,100);
        var again = w.drainOutputs();
        check(again.size()==1 && again.get(0).location().equals(ENTRY.next(1)), "route not restored");
    }

    static void run() throws IOException {
        geometry();
        ports();
        signal();
        reroute();
        for (boolean stall : new boolean[]{false,true}) {
            String name = stall ? "stall" : "rolling";
            String golden = Files.readString(Path.of("docs/m0",name+".csv")).replace("\r\n","\n");
            check(Replay.trace(stall).equals(golden),"M0 trace diverged: "+name);
        }
        System.out.println("PASS ports: geometry, matching, sampling, rerouting and both M0 traces");
    }
}
