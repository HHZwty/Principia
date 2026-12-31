package industry.core;

import java.util.Set;
import static industry.core.Axis.*;
import static industry.core.Scenes.*;
import static industry.core.Workshop.State.*;

/** Independent motors deliberately let either nip or a belt stop without the others. */
final class StripChecks {
    private static final Lane BELT=ENTRY.next(1), END=BELT.next(1);
    private static final Workpiece LONG=Workpiece.steel(.1,.020,1.25,1050);
    private static final Pos MOTOR=END.pos().offset(X,-3);
    private StripChecks() {}
    private static void check(boolean value,String detail) {
        if (!value) throw new AssertionError(detail);
    }
    private static void near(double a,double b) {
        check(Math.abs(a-b)<1e-9,a+" vs "+b);
    }
    private static Workshop line(double length,double ratio,int sign,int spacing) {
        Workshop w=new Workshop();
        Lane end=new Lane(ROOT.offset(Z,spacing*sign),Z);
        rolls(w,ROOT,.49,sign*3,4e6,false);
        rolls(w,end.pos(),.49,sign*3*ratio,4e6,false);
        for (int i=1;i<spacing;i++) {
            Pos p=ROOT.offset(Z,i*sign);
            w.place(p,Part.belt(X,.25));
            w.place(p.offset(X,-1),Part.motor(X,sign*4,2000));
        }
        for (Lane l:new Lane[]{ENTRY,end}) w.place(l.pos().offset(X,-1).offset(Y,-1),Part.frame());
        check(w.setGapM(ENTRY,.010) && w.setGapM(end,.005),"test gaps");
        check(w.feed(ENTRY,sign,Workpiece.steel(.1,.020,length,1050)),"test feed");
        return w;
    }
    private static Workshop hold() {
        Workshop w=line(1.25,1,1,2);
        advance(w,80);
        check(w.strip(ENTRY).orElseThrow().state()==PILEUP,"no hold");
        near(w.read(ENTRY).orElseThrow().progress(),.8);
        return w;
    }
    private static Workshop reload(Workshop w) {
        try {
            Workshop copy=Workshop.restore(w.snapshot());
            check(java.util.Arrays.equals(w.snapshot(),copy.snapshot()),"noncanonical save");
            return copy;
        } catch (java.io.IOException e) { throw new AssertionError(e); }
    }
    private static void one(Workshop w,Workpiece expected,Workshop.Reason reason) {
        var out=w.drainOutputs();
        check(out.size()==1 && out.get(0).reason()==reason,"missing or duplicate output "+out);
        Workpiece p=out.get(0).piece();
        near(p.thickness(),expected.thickness()); near(p.length(),expected.length()); near(p.mass(),expected.mass());
        for (Lane l:w.lanes()) check(!w.reserved(l) && w.read(l).orElseThrow().piece().isEmpty(),"orphan "+l);
    }
    static void run() {
        for (double len:new double[]{.0039,.999999,1}) {
            Workshop w=line(len,1,1,2);
            boolean seen=false;
            for (int i=0;i<140;i++) {
                w.tick();
                check(w.strip(ENTRY).isEmpty(),"false overlap");
                seen|=w.read(BELT).orElseThrow().piece().isPresent();
            }
            check(seen,"short stock skipped conveyor");
            one(w,Workpiece.steel(.1,.005,len*4,1050),Workshop.Reason.EXIT);
        }
        Workshop loose=line(2.5,1,1,2);
        check(loose.extract(ENTRY).isPresent() && loose.feed(ENTRY,1,Workpiece.steel(.1,.010,2.5,1050)),"loose setup");
        for (int i=0;i<200;i++) {
            loose.tick();
            check(loose.strip(ENTRY).isEmpty(),"no pressure at first stand");
        }
        one(loose,LONG.reducedTo(.005),Workshop.Reason.EXIT);
        // Independent motors droop differently under load. Test the actual flow limits, not their setpoints.
        check(Station.flowState(.98999)==PILEUP && Station.flowState(.99)==DUAL
                && Station.flowState(1.01)==DUAL && Station.flowState(1.01001)==TENSION,"flow tolerance");
        Workshop just=line(1.000001,1,1,2);
        advance(just,80);
        check(just.reserved(END),"missed a positive overlap");
        Workshop reverse=line(1.6,1,-1,3);
        advance(reverse,80);
        near(reverse.strip(ENTRY).orElseThrow().spacingM(),3);
        check(reverse.reserved(ENTRY.next(-1)) && reverse.reserved(ENTRY.next(-1).next(-1)),"reverse belt chain");
        Workshop blocked=line(1.25,1,1,2);
        for (int i=0;i<70;i++) blocked.tickInterlocked(Set.of(),Set.of(),(from,out,to,dir,p)->!END.equals(to));
        check(blocked.read(ENTRY).orElseThrow().state()==STRIP_WAIT && !blocked.reserved(BELT),"partial reservation");
        near(blocked.read(ENTRY).orElseThrow().progress(),.8);
        blocked.tickInterlocked();
        check(blocked.reserved(BELT),"admission retry");

        Workshop w=reload(hold());
        check(w.strip(BELT).equals(w.strip(END)) && w.strip(END).equals(w.strip(ENTRY)),"split ownership");
        near(w.strip(ENTRY).orElseThrow().inFlightM3(),.002);
        check(w.diagnose(END).orElseThrow().shafts().get(0).requiredTorque()>10000,"downstream free torque");
        for (Lane l:new Lane[]{BELT,END}) {
            check(w.reserved(l) && !w.feed(l,1,LONG) && w.extract(l).isEmpty(),"borrowed piece accessible");
        }
        check(!w.setGapM(END,.008),"gap changed during bite");
        w.place(new Pos(20,0,0),Part.belt(X,.25)); w.commit();
        check(w.reserved(END),"unrelated edit dropped bite");
        w.place(MOTOR,Part.motor(X,7,4e6)); advance(w,12);
        check(w.strip(END).orElseThrow().state()==TENSION,"missing tension");
        for (Lane lane:new Lane[]{ENTRY,BELT,END}) {
            w.tickInterlocked(Set.of(lane),Set.of());
            check(w.strip(END).orElseThrow().state()==STRIP_STOPPED,"brake ignored "+lane);
        }
        w.remove(MOTOR); w.tickInterlocked();
        near(w.read(ENTRY).orElseThrow().progress(),.8);
        check(w.strip(END).orElseThrow().state()==STRIP_STOPPED,"unpowered");
        w=reload(w);
        w.place(MOTOR,Part.motor(X,6,4e6));
        for (int i=0;i<30 && w.strip(END).orElseThrow().consumedM()==0;i++) w.tickInterlocked();
        var bite=w.strip(END).orElseThrow();
        check(bite.consumedM()>0 && bite.state()==DUAL,"did not resume");
        near(bite.consumedM()+bite.spacingM(),w.read(ENTRY).orElseThrow().progress()*2.5);
        w=reload(w);
        for (int i=0;i<30 && w.reserved(END);i++) w.tickInterlocked();
        near(w.read(END).orElseThrow().progress(),.2);
        check(!w.reserved(BELT) && w.extract(ENTRY).isEmpty(),"transfer not atomic");
        advance(w,100);
        one(w,LONG.reducedTo(.005),Workshop.Reason.EXIT);
        w=hold();
        check(w.extract(ENTRY).orElseThrow().equals(LONG) && !w.reserved(BELT) && !w.reserved(END),"unsafe refund");
        advance(w,100);
        check(w.drainOutputs().isEmpty(),"ghost after refund");
        for (Pos remove:new Pos[]{ROOT,BELT.pos(),END.pos().offset(Y,1)}) {
            w=hold(); w.remove(remove); w.commit();
            advance(w,100);
            one(w,LONG,Workshop.Reason.DISMANTLED);
        }
        System.out.println("PASS strip: threshold, reverse, hold, dual load, power, reload, progress, volume and refunds");
    }
}
