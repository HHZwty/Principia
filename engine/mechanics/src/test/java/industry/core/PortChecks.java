package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;
import industry.foundation.Port;
import industry.foundation.IndustrialModule;
import industry.foundation.Connection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static industry.foundation.Axis.*;
import static industry.foundation.Port.*;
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

    private static void pulleyTrain() throws IOException {
        Part large=Part.pulley(X,.375,Part.POSITIVE), small=Part.pulley(X,.125,Part.NEGATIVE);
        Part span=Part.driveBelt(X);
        check(link(large,small,Z,Domain.ROTATION) instanceof Connection.Drive d && d.ratio()==3,"open drive");
        check(link(small,large,Z,Domain.ROTATION)==null,"bare rims");
        check(link(large,Part.belt(X,.25),Z,Domain.ROTATION)==null,"crossed domains");
        check(link(span,Part.shaft(X),X,Domain.ROTATION)==null,"virtual axle exposed");
        check(link(span,span,X,Domain.ROTATION)==null,"parallel straps");
        check(link(large,span,Y,Domain.ROTATION)==null,"vertical coupling");
        var w=new Workshop();
        Pos middle=ROOT.offset(Z,2), end=ROOT.offset(Z,3);
        w.place(ROOT.offset(X,-1),Part.motor(X,60,60000));
        w.place(ROOT,large);
        w.place(ROOT.offset(Z,1),span);
        w.place(middle,Part.pulley(X,.25,Part.BOTH));
        w.place(end,small);
        for(int i=0;i<50;i++) w.tickInterlocked();
        check(w.speed(ROOT)>0 && Math.abs(w.speed(end)-3*w.speed(ROOT))<1e-9
                && w.speed(end)<=48.00001 && w.rating(end).orElseThrow().governed(),"ratio or governor");
        check(w.read(ENTRY).isEmpty() && w.read(ENTRY.next(1)).isEmpty(),"material station on drive");
        w=Workshop.restore(w.snapshot());
        check(w.powered(end) && w.speed(middle)==w.speed(end)/2,"restored takeoff");
        w.place(middle.offset(X,1),Part.gear(X,40));
        w.place(end.offset(X,1),Part.gear(X,40));
        w.commit();
        check(w.locked(ROOT),"contradictory gear return did not lock");
        w.remove(end.offset(X,1));
        w.remove(ROOT.offset(Z,1));
        w.commit();
        check(!w.locked(ROOT) && !w.powered(end),"broken belt still driving");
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

    private static void variableDrive() throws IOException {
        double ratio=4.0/3;
        check(Cvt.parse("4 / 3")==ratio && Cvt.parse(".5")==.5,"fractional target");
        for (String bad:new String[]{"NaN","1/0","1/2/3","2.001",".49","1e0","/"})
            check(Double.isNaN(Cvt.parse(bad)),"invalid CVT edit");
        Pos box=ROOT.offset(X,1), wheel=ROOT.offset(X,2);
        Workshop w=new Workshop();
        w.place(ROOT,Part.motor(X,3,1000)); w.place(box,Part.cvt(X,true)); w.place(wheel,Part.flywheel(X,30));
        check(w.setCvtTarget(box,ratio),"set CVT");
        w.tickInterlocked();
        check(w.partsView().get(box).cvt().ratio()==1.025,"ramp");
        w.lockCvt(box,true);
        w=Workshop.restore(w.snapshot());
        check(!w.setCvtTarget(box,2),"saved lock");
        var in=w.watchSpeed(box,ROOT,1);
        var out=w.watchSpeed(box,wheel,1);
        for(int i=0;i<13;i++) w.tickInterlocked();
        check(Math.abs(in.latest().orElseThrow().radiansPerSecond()-w.speed(ROOT))<1e-12
                && Math.abs(out.latest().orElseThrow().radiansPerSecond()-w.speed(wheel))<1e-12,"per-end tachometers");
        check(w.partsView().get(box).cvt().ratio()==ratio && Math.abs(w.speed(wheel)/w.speed(ROOT)-ratio)<1e-12,"exact ratio");
        check(Math.abs(w.observe(wheel).orElseThrow().shaft().signedStartingTorque()-750)<1e-8,"torque conversion");
        var output=w.observe(box).orElseThrow().output(w.partsView().get(box).cvt());
        check(Math.abs(output.shaft().signedStartingTorque()-750)<1e-8
                && Math.abs(output.shaft().speed()-w.speed(wheel))<1e-12,"meter at CVT output");
        w.remove(ROOT); w.lockCvt(box,false); w.setCvtTarget(box,2);
        double energy=w.observe(wheel).orElseThrow().energyJ();
        check(energy>0,"spinning");
        for(int i=0;i<300;i++) {
            if(i%60==0) w.setCvtTarget(box,i%120==0 ? .5 : 2);
            double phase=w.angle(wheel);
            w.tick();
            double next=w.observe(wheel).orElseThrow().energyJ();
            check(next<=energy+1e-9 && w.angle(wheel)>=phase,"passive shift energy and phase");
            energy=next;
        }
        w.setCvtTarget(box,2); w.tickInterlocked();
        check(w.partsView().get(box).cvt().ratio()==.5,"unpowered hold");
        w.place(ROOT,Part.motor(X,3,1000)); w.tickInterlocked();
        check(w.partsView().get(box).cvt().ratio()==.525,"resume");
        w.place(box,Part.cvt(X,false)); w.setCvtTarget(box,2);
        for(int i=0;i<40;i++) w.tickInterlocked();
        check(Math.abs(w.speed(wheel)/w.speed(ROOT)-.5)<1e-12,"backdrive");
        // Gear bypass forces 1:1 between the two ends.
        for(Pos p:new Pos[]{ROOT,wheel}) {
            w.place(p,Part.gear(X,40)); w.place(p.offset(Z,1),Part.gear(X,40));
        }
        w.place(box.offset(Z,1),Part.shaft(X)); w.place(ROOT.offset(X,-1),Part.motor(X,3,1000));
        w.tickInterlocked(); check(w.locked(box),"ratio conflict");
        w.setCvtTarget(box,1);
        for(int i=0;i<40;i++) w.tickInterlocked();
        check(!w.locked(box) && w.speed(box)>0,"restore compatible ratio");
    }

    static void run() throws IOException {
        variableDrive();
        System.out.println("PASS CVT ramp, readback, torque, energy, backdrive and loop recovery");
        geometry();
        pulleyTrain();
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
