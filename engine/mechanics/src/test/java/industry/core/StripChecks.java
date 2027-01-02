package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.util.Set;
import static industry.foundation.Axis.*;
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
    private static final Lane LAST=END.next(1).next(1);
    private static final Pos LAST_DRIVE=LAST.pos().offset(X,-3);
    private static final Workpiece PLATE=Workpiece.steel(.1,.010,2.5,1050);
    private static Workshop train(int sign,double length,double... speeds) {
        Workshop w=new Workshop();
        double[] gaps={.006,.005,.004,.003};
        for (int i=0;i<speeds.length;i++) {
            Pos p=ROOT.offset(Z,sign*2*i);
            rolls(w,p,.49,sign*speeds[i],4e6,false);
            w.place(p.offset(X,-1).offset(Y,-1),Part.frame());
            if (i==0) continue;
            Pos belt=p.offset(Z,-sign);
            w.place(belt,Part.belt(X,.25));
            w.place(belt.offset(X,-1),Part.motor(X,sign*4,2000));
        }
        w.commit();
        for (int i=0;i<speeds.length;i++)
            check(w.setGapM(new Lane(ROOT.offset(Z,sign*2*i),Z),gaps[i]),"train gaps");
        check(w.feed(ENTRY,sign,Workpiece.steel(.1,.010,length,1050)),"train feed");
        return w;
    }
    private static Workshop triple() {
        Workshop w=train(1,2.5,3,5,3);
        advance(w,90);
        var s=w.strip(ENTRY).orElseThrow();
        check(s.stands()==3 && s.pair()==2 && s.state()==PILEUP,"wrong slow span "+s);
        near(s.targetRatio(),1.2);
        near(s.inFlightM3(),.0022);
        near(w.read(ENTRY).orElseThrow().progress(),.88);
        near(w.strip(END).orElseThrow().section().thickness(),.006);
        near(w.strip(END).orElseThrow().consumedM(),.010*2/.006*.5);
        near(w.strip(LAST).orElseThrow().section().thickness(),.005);
        near(w.strip(LAST).orElseThrow().consumedM(),0);
        return w;
    }
    private static void multi() {
        Workshop held=triple();
        Pos cause=LAST.pos().offset(Z,1);
        held.setInterlocks(java.util.Map.of(LAST_DRIVE,cause));
        for (int i=0;i<12;i++) held.tickInterlocked();
        for (Lane occupied:java.util.List.of(ENTRY,BELT,END,END.next(1),LAST))
            check(cause.equals(held.holdCause(occupied.pos())),"missing seam hold "+occupied);
        near(held.read(ENTRY).orElseThrow().progress(),.88);
        check(held.extract(ENTRY).orElseThrow().equals(PLATE) && !held.reserved(LAST),"cannot reclaim held stock");
        held.setInterlocks(java.util.Map.of(LAST_DRIVE,cause));
        check(held.holdCause(ENTRY.pos())==null,"stale reservation after take");
        // At 2.2 m the input volume exactly fills the two spans: no triple bite.
        for (double length:new double[]{2.199999,2.2,2.200001}) {
            Workshop w=train(1,length,3,5,3);
            advance(w,90);
            check(w.strip(LAST).orElseThrow().stands()==(length>2.2 ? 3 : 2),"triple threshold");
        }
        Workshop w=train(1,2.5,3,5,3);
        for (int i=0;i<80;i++) w.tickInterlocked(Set.of(),Set.of(),(from,out,to,dir,p)->!LAST.equals(to));
        check(w.read(ENTRY).orElseThrow().state()==STRIP_WAIT && !w.reserved(LAST) && w.reserved(END),"lost active span while waiting");
        double load=w.diagnose(END).orElseThrow().shafts().get(0).requiredTorque();
        w=reload(w);
        check(w.reserved(END) && !w.reserved(LAST),"reload bypassed admission");
        w.tickInterlocked();
        check(w.reserved(LAST),"failed admission retry");
        near(w.diagnose(END).orElseThrow().shafts().get(0).requiredTorque(),load);
        w=reload(triple());
        for (Lane lane:new Lane[]{BELT,END,END.next(1),LAST}) {
            check(!w.feed(lane,1,LONG) && w.extract(lane).isEmpty(),"multi duplicate");
            w.tickInterlocked(Set.of(lane),Set.of());
            check(w.strip(ENTRY).orElseThrow().state()==STRIP_STOPPED,"remote brake");
            advance(w,5);
        }
        w.place(LAST_DRIVE,Part.motor(X,7,4e6)); advance(w,5);
        check(w.strip(END).orElseThrow().state()==TENSION,"remote tension");
        w.remove(LAST_DRIVE); w.tickInterlocked();
        check(w.strip(ENTRY).orElseThrow().state()==STRIP_STOPPED,"remote power loss");
        w=reload(w);
        w.place(LAST_DRIVE,Part.motor(X,6,4e6));
        for (int i=0;i<30 && w.strip(LAST).orElseThrow().consumedM()==0;i++) w.tickInterlocked();
        check(w.strip(LAST).orElseThrow().consumedM()>0,"no three-way advance");
        w=reload(w);
        for (int i=0;i<30 && w.reserved(END);i++) w.tickInterlocked();
        check(!w.reserved(BELT) && w.strip(LAST).orElseThrow().owner().equals(END),"handoff lost head");
        near(w.read(END).orElseThrow().progress(),.52);
        near(w.strip(LAST).orElseThrow().consumedM(),.6);
        advance(w,150);
        one(w,PLATE.reducedTo(.004),Workshop.Reason.EXIT);
        for (int i=0;i<5;i++) {
            w=triple(); w.remove(ROOT.offset(Z,i)); w.commit(); advance(w,30);
            one(w,PLATE,Workshop.Reason.DISMANTLED);
        }
        w=triple();
        check(w.extract(ENTRY).orElseThrow().equals(PLATE),"wrong refund");
        for (Lane l:w.lanes()) check(w.strip(l).isEmpty(),"stranded link");
        w=train(-1,4,3,5,6,4);
        advance(w,100);
        check(w.strip(ENTRY).orElseThrow().stands()==4 && w.strip(ENTRY).orElseThrow().pair()==3,"reverse fourth stand");
        w=reload(w);
        w.place(ROOT.offset(Z,-6).offset(X,-3),Part.motor(X,-7.5,4e6));
        advance(w,180);
        one(w,Workpiece.steel(.1,.010,4,1050).reducedTo(.003),Workshop.Reason.EXIT);
        // Back pressure: new material can enter a released stand while the
        // preceding sheet still owns the next one. Keep the exit blocked first.
        w=train(1,2.5,3,5,6);
        int fed=1;
        for (int i=0;i<850;i++) {
            if (fed<6 && w.feed(ENTRY,1,PLATE)) fed++;
            if (i<180) w.tickInterlocked(Set.of(),Set.of(),(from,out,to,dir,p)->to!=null);
            else w.tickInterlocked();
            if (i==175) {
                check(fed==2 && w.pendingOutputs().isEmpty() && w.reserved(END)
                        && w.read(ENTRY).orElseThrow().state()==STRIP_WAIT
                        && w.read(LAST).orElseThrow().state()==OUTPUT_BLOCKED,"pipeline back pressure");
                near(w.read(ENTRY).orElseThrow().progress(),.88);
                w=reload(w);
            }
        }
        var plates=w.drainOutputs();
        check(fed==6 && plates.size()==6,"pipeline count");
        for (var out:plates) {
            check(out.reason()==Workshop.Reason.EXIT,"pipeline exit");
            near(out.piece().mass(),PLATE.mass()); near(out.piece().length(),6.25);
        }
        System.out.println("PASS multi: thresholds, admission, load, faults, handoffs, dismantling, reverse four stands and save/load");
    }
    static void run() {
        multi();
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
