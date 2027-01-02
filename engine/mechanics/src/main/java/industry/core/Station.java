package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;
import industry.foundation.Port;
import industry.foundation.IndustrialModule;
import industry.foundation.Connection;

import java.util.Map;

import static industry.core.Workshop.State.*;

/** 一个辊隙、输送带或剪板机，容量一批。工件整批通过后再提交变形，避免半成品被重复结算。 */
final class Station implements IndustrialModule {
    private final Port.Material opening;
    private Route negative, positive;
    private StripPath backward, forward;
    // An intermediate stand is the end of one span and the start of the next.
    // Only the first stand has inventory; each following stand gets one load.
    private Bite incoming, outgoing;

    private record Route(Lane next, Station receiver, double widthM) {}

    @Override
    public Port port(Axis normal, int side, Port.Domain domain) {
        return normal == lane.axis() && domain == Port.Domain.MATERIAL ? opening : null;
    }

    // Lane identifies the saved station. Its physical mouth may be on the opposite lip
    // if a crossing roll occupies the nominal approach. Never detour around a wall.
    Lane mouth(int side, Map<Lane,Station> stations, Map<Pos,Part> parts) {
        Lane next=lane.next(side);
        Part adjacent=parts.get(next.pos());
        if (nip!=null && adjacent!=null && adjacent.isRoll() && adjacent.axis()==nip.a().axis()
                && !stations.containsKey(next)) return new Lane(lane.pos().offset(nip.normal(),1),lane.axis());
        return lane;
    }

    void bind(int side, Lane mouth, Map<Lane,Station> receivers) {
        Lane next=mouth.next(side);
        Station target=receivers.get(next);
        // A belt carries flat stock. Sharing a travel axis alone does not turn a
        // vertical strip onto its side, nor connect two perpendicular roll gaps.
        if (target!=null && surfaceNormal()!=target.surfaceNormal()) target=null;
        double width=opening.widthM();
        if (target!=null) {
            var link=Connection.between(mouth.pos(),this,next.pos(),target,Port.Domain.MATERIAL);
            width=link.orElse(null) instanceof Connection.Passage p ? p.widthM() : 0;
        }
        Route route=new Route(next,target,width);
        if (side<0) negative=route; else positive=route;
    }
    private Axis surfaceNormal() { return nip==null ? Axis.Y : nip.normal(); }
    private Route route(int side) { return side>0 ? positive : negative; }
    Lane portLane(int side) { return route(side).next(); }
    Lane receiver(int side) { Station s=route(side).receiver(); return s==null ? null : s.lane; }
    // In-flight strip reservations couple all occupied spans, including the belts.
    Pos upstreamAnchor() { return incoming==null ? null : incoming.path.source.lane.pos(); }
    int direction() { return occupied() ? direction : 0; }
    final Lane lane;
    final Nip nip;
    private double workingGapM;
    private final Part transport;
    private int cutMm;
    RotaryShear rotary;
    private Deformation.Plan plan;
    private Workpiece piece;
    private double distance;
    private int direction;
    private Workshop.State state = EMPTY;

    Station(Nip nip) {
        this.workingGapM = nip.gap();
        this.opening = new Port.Material(nip.width(), Port.Direction.BOTH);
        this.lane = Lane.of(nip);
        this.nip = nip;
        this.transport = null;
    }

    Station(Pos pos, Part belt) {
        this.opening = new Port.Material(1, Port.Direction.BOTH);
        this.lane = new Lane(pos, belt.axis() == Axis.X ? Axis.Z : Axis.X);
        this.nip = null;
        this.transport = belt;
        if (belt.kind()==Kind.SHEAR) cutMm=500;
    }

    boolean occupied() { return piece != null; }
    double gapM() { return workingGapM; }
    record Snapshot(double settingM, Workshop.State state, Workpiece piece, int direction, double distance, int spans) {}

    Snapshot snapshot() {
        int spans=0;
        if (occupied()) for (Bite b=outgoing;b!=null;b=b.path.end.outgoing) spans++;
        return new Snapshot(rotary!=null ? rotary.angle() : cutMm>0 ? cutMm/1000.0 : workingGapM,state,piece,occupied() ? direction : 0,distance,spans);
    }

    void restore(Snapshot s) {
        // Only the new station uses the setting slot for the angle in radians, without round-trip conversion.
        if (rotary!=null) {
            rotary.restore(s.settingM);
            if ((s.state==OUTPUT_BLOCKED)!=rotary.atCut() || (s.state==EMPTY && s.settingM!=0))
                throw new IllegalArgumentException("Invalid knife index");
        } else if (cutMm>0) {
            int mm=(int)Math.round(s.settingM*1000);
            if (s.settingM!=mm/1000.0 || !setCutLengthMm(mm)) throw new IllegalArgumentException("Invalid stop");
        } else if (s.settingM != workingGapM && !setGapM(s.settingM)) throw new IllegalArgumentException("Invalid gap");
        if (s.state == EMPTY) {
            if (s.piece != null || s.direction != 0 || s.distance != 0)
                throw new IllegalArgumentException("Invalid empty station");
            return;
        }
        if (s.piece == null || !Double.isFinite(s.distance) || s.distance < 0
                || !insert(s.piece,s.direction)) throw new IllegalArgumentException("Invalid batch");
        state = s.state;
        distance = s.distance;
        if (ready()) plan = null; // 已经完成变形，阻塞期间禁止二次结算
        else if (rotary==null && distance >= travel()) throw new IllegalArgumentException("Bad progress");
    }
    int cutLengthMm() { return cutMm; }
    boolean setCutLengthMm(int mm) {
        if (cutMm==0 || occupied() || !PlateShear.valid(mm)) return false;
        cutMm=mm;
        return true;
    }
    boolean adjustable() { return nip != null; }

    /** 仅模拟压下行程，最大开口由辊径决定，不改变主轴中心的方块坐标。 */
    boolean setGapM(double gap) {
        if (occupied() || reserved() || nip == null || !(gap >= 1e-6 && gap <= nip.gap())) return false;
        workingGapM = gap;
        return true;
    }
    boolean ready() { return state == OUTPUT_BLOCKED; }
    boolean sameStructure(Station other) {
        return (rotary==null || other.rotary!=null && rotary.assembled==other.rotary.assembled)
                && java.util.Objects.equals(nip, other.nip) && java.util.Objects.equals(transport, other.transport);
    }

    void dispatch(Map<Pos,Part> parts, java.util.Set<Pos> claimed, Workshop.Transfer transfer,
                  java.util.function.BiConsumer<Lane,Workpiece> eject) {
        // Commit after every station has moved: iteration order cannot give the second
        // stand an extra step. Its already rolled length is the excess over the span.
        if (outgoing!=null && occupied() && distance>=travel()) {
            Station end=outgoing.path.end;
            end.piece=plan.output();
            end.plan=outgoing.downstream;
            end.direction=direction;
            end.distance=end.piece.length()-outgoing.path.spacing();
            end.state=end.outgoing==null ? WAITING : DUAL;
            outgoing.release(); // The remaining spans now start at end.
            extract();
            return;
        }
        if (!ready() || rotary!=null && !rotary.running(direction)) return;
        Route route=route(direction);
        Station to=route.receiver();
        Pos dest=route.next().pos();
        if (piece.width()>route.widthM() || claimed.contains(dest)
                || (to==null ? parts.containsKey(dest) : to.occupied() || to.reserved())) return;

        // Nothing has been cut yet. Reserve both destinations before changing ownership.
        Workpiece head=piece, tail=null;
        Lane scrap=null;
        double cutAt=rotary==null ? cutMm/1000.0 : RotaryShear.cutAt(piece,distance);
        if (cutAt>0 && piece.length()>cutAt+PlateShear.EPS) {
            var cut=piece.shear(cutAt).orElseThrow();
            head=cut.head();
            tail=cut.tail();
            if (rotary==null && tail.length()+PlateShear.EPS<cutAt) {
                scrap=new Lane(lane.pos().offset(Axis.Y,-1),Axis.Y);
                if (parts.containsKey(scrap.pos()) || claimed.contains(scrap.pos())
                        || (transfer!=null && !transfer.allow(lane,scrap,null,direction,tail))) return;
            }
        }
        // A final full pitch is a requested part. An undersized rotary tail keeps its origin.
        if (head==piece && piece.remnant() && cutAt>0 && Math.abs(piece.length()-cutAt)<=PlateShear.EPS)
            head=new Workpiece(piece.material(),piece.width(),piece.thickness(),piece.length(),piece.temperatureC());
        if (to!=null && to.rotary!=null && !to.rotary.running(direction)) return;
        if (to!=null && !to.accepts(head)) return;
        if (transfer!=null && !transfer.allow(lane,route.next(),to==null ? null : to.lane,direction,head)) return;
        if (to!=null && !to.insert(head,direction)) return;
        claimed.add(dest);
        if (to==null) eject.accept(route.next(),head);
        if (scrap!=null) {
            claimed.add(scrap.pos());
            eject.accept(scrap,tail);
        }
        extract();
        if (tail!=null && scrap==null) {
            if (!insert(tail,direction)) throw new IllegalStateException("Invalid shear tail");
            if (rotary!=null) distance=rotary.resume();
        }
    }

    private double travel() {
        // 轧制按入口端送入的原料长度结算。输送带只移动一格。
        if (cutMm>0) return cutMm/1000.0;
        return nip == null ? 1 : piece.length();
    }

    Workshop.Reading read() {
        return new Workshop.Reading(state, ready() ? 1 : occupied() ? (rotary==null ? distance / travel() : rotary.progress()) : 0,
                plan == null ? 0 : plan.force(), java.util.Optional.ofNullable(piece));
    }

    private boolean accepts(Workpiece input) {
        if (reserved()) return false;
        if (rotary!=null) return !occupied() && rotary.assembled && PlateShear.stock(input);
        return !occupied() && input.width()<=opening.widthM() && (cutMm==0 || PlateShear.accepts(input,cutMm));
    }

    /** false 表示未接收，物料所有权留在上游。 */
    boolean insert(Workpiece input, int sign) {
        if (!accepts(input)) return false;
        if (sign != -1 && sign != 1) throw new IllegalArgumentException("方向取 ±1");
        if (nip != null && workingGapM > 0) {
            plan = Deformation.plan(input, workingGapM, nip.a().radius(), nip.b().radius(),
                    nip.a().toothed(), nip.b().toothed());
        }
        piece = input;
        direction = sign;
        state = WAITING;
        return true;
    }

    Workpiece extract() {
        if (reserved()) return null;
        for (Station s=this;s.outgoing!=null;) {
            Station end=s.outgoing.path.end;
            s.outgoing.release();
            s=end;
        }
        Workpiece taken = piece;
        piece = null;
        if (rotary!=null) rotary.restore(0);
        distance = 0;
        plan = null;
        state = EMPTY;
        return taken;
    }

    private boolean needsCut() {
        return cutMm>0 && occupied() && piece.length()>cutMm/1000.0+PlateShear.EPS;
    }
    private void shearLoad(Map<Pos,Double> torques) {
        if (rotary!=null && occupied() && !ready() && rotary.powered())
            torques.merge(rotary.knife,PlateShear.torque(piece),Double::sum);
        if (!ready() && needsCut()) torques.merge(lane.pos(),PlateShear.torque(piece),Double::sum);
    }
    void describeLoad(Map<Pos, Double> torques) {
        shearLoad(torques);
        Deformation.Plan load=incoming!=null && nip!=null ? incoming.downstream : plan;
        if (load!=null && load.bites() && nip.a().supported() && nip.b().supported()) {
            torques.merge(nip.a().start(), load.torqueA(), Double::sum);
            torques.merge(nip.b().start(), load.torqueB(), Double::sum);
        }
    }

    Diagnosis diagnose(Map<Pos, Part> parts, DriveNetwork drive, Map<Pos,Double> loads) {
        var shafts = new java.util.ArrayList<Diagnosis.Shaft>();
        var missing = new java.util.ArrayList<Pos>();
        if (nip == null) {
            shafts.add(drive.inspect(lane.pos(),loads));
            if (rotary!=null && rotary.assembled) shafts.add(drive.inspect(rotary.knife,loads));
        }
        else for (RollAssembly roll : java.util.List.of(nip.a(),nip.b())) {
            shafts.add(drive.inspect(roll.start(),loads));
            for (int end : new int[]{-1,roll.length()}) {
                Pos p = roll.start().offset(roll.axis(),end);
                if (!Geometry.hasSupport(parts,p,roll.axis())) missing.add(p);
            }
        }
        String action = switch (state) {
            case EMPTY -> reserved() ? "连续带材占用，请在上游轧机退料" : "工位空闲，可以送料";
            case STRIP_WAIT -> "带头到达后架，检查输送带、后架自动送料、辊隙和占用";
            case DUAL -> "连续咬入，取料请在最上游操作";
            case PILEUP -> "堆钢风险，调快后架或调慢前架";
            case TENSION -> "拉紧风险，调慢后架或调快前架";
            case STRIP_STOPPED -> "连轧暂停，检查各架及输送带的动力、负载和旋向";
            case WAITING -> "已接收工件，等待下一刻计算";
            case MOVING -> "工件正在通过";
            case UNSUPPORTED -> "在缺支撑坐标安装同轴轴承，并在轴承侧面放置机架";
            case CLOSED_GAP -> "退料后增大辊隙，几何开口为零时需更换小直径辊";
            case NO_GRIP -> "退料后增大辊隙、分道压下或换用齿面辊";
            case WRONG_DIRECTION -> "检查各轴角速度符号，让两侧接触面都朝送料方向运动";
            case STALLED -> shafts.stream().anyMatch(Diagnosis.Shaft::locked)
                    ? "传动网络锁定，检查齿轮闭环速比和部件参数"
                    : "检查停转轴的动力连接和启动扭矩，必要时减速增扭或降低负载";
            case OUTPUT_BLOCKED -> {
                Route route = direction > 0 ? positive : negative;
                if (route.receiver()==null && parts.containsKey(route.next().pos())) yield "清理出口障碍或对齐相邻物料端口";
                if (piece.width() > route.widthM()) yield "下游开口过窄，需容纳 " + piece.width() + " m 宽的工件";
                if (route.receiver() != null && route.receiver().occupied()) yield "下游有工件，请先疏通下游";
                yield "等待出口或下游接收，请检查通路、动力、方向、自动送料和辊隙";
            }
        };
        int positive = nip == null ? (transport.axis()==Axis.X ? 1 : -1) : nip.feedSign();
        return new Diagnosis(read(),workingGapM,occupied() ? direction*positive : 0,
                shafts,missing,ready() ? java.util.Optional.of(portLane(direction)) : java.util.Optional.empty(),action);
    }

    /** 先汇总全厂负载，再统一求解驱动。即使静止也施加负载，避免欠扭矩反复启停。 */
    void load(Map<Pos, Double> torques) {
        describeLoad(torques);
        if (!occupied() || ready() || nip == null) return;
        if (plan == null) {
            state = CLOSED_GAP;
        } else if (!plan.bites()) {
            state = NO_GRIP;
        } else if (plan.force() > 0 && (!nip.a().supported() || !nip.b().supported())) {
            state = UNSUPPORTED;
        }
    }

    void advance(DriveNetwork drive, double dt, Workshop.Transfer transfer) {
        if (rotary!=null) {
            rotary.disengage();
            if (!occupied() || ready()) return;
            if (!rotary.running(direction)) {
                state=!rotary.powered() || drive.speed(lane.pos())==0 || drive.speed(rotary.knife)==0
                        ? STALLED : WRONG_DIRECTION;
                return;
            }
            distance=rotary.advance(distance,direction,dt);
            // Extremely slow feed: skip an empty stroke instead of manufacturing a unit.
            if (rotary.atCut() && RotaryShear.cutAt(piece,distance)==0) distance+=rotary.resume();
            state=rotary.atCut() ? OUTPUT_BLOCKED : distance>0 ? MOVING : WAITING;
            return;
        }
        if (!occupied() || ready() || state == CLOSED_GAP || state == NO_GRIP || state == UNSUPPORTED)
            return;
        double velocity=velocity(drive,direction);
        if (outgoing!=null) {
            advanceStrip(drive,dt,transfer,velocity);
            return;
        }
        if (velocity <= 1e-9) {
            state = velocity < -1e-9 ? WRONG_DIRECTION : STALLED;
            return;
        }
        state = MOVING;
        double before=distance;
        distance += velocity * dt;
        StripPath path=path();
        if (path!=null && distance*elongation()>=path.spacing()-1e-12) {
            // Stop exactly at first contact; apply the extra load before any joint travel.
            distance=Math.max(before,path.spacing()/elongation());
            state=STRIP_WAIT;
            if (path.admit(transfer,direction,plan.output())) state=outgoing.status(drive,direction);
            return;
        }
        if (distance >= travel()) {
            if (plan != null) piece = plan.output();
            plan = null;
            state = OUTPUT_BLOCKED;
        }
    }

    private double velocity(DriveNetwork drive,int sign) {
        if (nip==null) return sign*(transport.axis()==Axis.X ? 1 : -1)*drive.speed(lane.pos())*transport.radius();
        double a=sign*nip.feedSign()*drive.speed(nip.a().start())*nip.a().radius();
        double b=-sign*nip.feedSign()*drive.speed(nip.b().start())*nip.b().radius();
        return Math.min(a,b);
    }

    // Only a straight, reciprocal run of ordinary conveyors can bridge these nips.
    // Bind once per geometry edit. Short stock never walks the belt or allocates a bite.
    private record StripPath(Station source, java.util.List<Station> belts, Station end) {
        int spacing() { return belts.size()+1; }
        static StripPath trace(Station source,int sign) {
            Station s=source;
            var belts=new java.util.ArrayList<Station>();
            while (true) {
                Station next=s.route(sign).receiver();
                if (next==null || next.route(-sign).receiver()!=s || !s.lane.next(sign).equals(next.lane)) return null;
                if (next.nip!=null) return belts.isEmpty() ? null : new StripPath(source,java.util.List.copyOf(belts),next);
                if (next.transport.kind()!=Kind.BELT) return null;
                belts.add(next);
                s=next;
            }
        }

        boolean admit(Workshop.Transfer transfer,int sign,Workpiece stock) {
            if (stock.width()>1 || !end.accepts(stock) || end.workingGapM<=0 || end.workingGapM>=stock.thickness()
                    || !end.nip.a().supported() || !end.nip.b().supported()) return false;
            for (Station belt:belts) if (!belt.accepts(stock)) return false;
            Deformation.Plan next=Deformation.plan(stock,end.workingGapM,end.nip.a().radius(),end.nip.b().radius(),
                    end.nip.a().toothed(),end.nip.b().toothed());
            if (!next.bites()) return false;
            if (transfer!=null) {
                // Test each span from its upstream nip, never from an empty conveyor.
                for (Station belt:belts)
                    if (!transfer.allow(source.lane,belt.lane,belt.lane,sign,stock)) return false;
                if (!transfer.allow(source.lane,end.lane,end.lane,sign,stock)) return false;
            }
            Bite shared=new Bite(this,next);
            source.outgoing=end.incoming=shared;
            for (Station belt:belts) belt.incoming=shared;
            return true;
        }
    }

    private record Bite(StripPath path, Deformation.Plan downstream) {
        void release() {
            path.source.outgoing=path.end.incoming=null;
            for (Station belt:path.belts) belt.incoming=null;
        }
        Workpiece stock() { return path.source.pass().output(); }
        double fraction() { return path.spacing()/stock().length(); }
        double target() { return path.source.input().thickness()/stock().thickness(); }
        Workshop.State status(DriveNetwork drive,int sign) {
            for (Station belt:path.belts) if (belt.velocity(drive,sign)<=1e-9) return STRIP_STOPPED;
            double a=path.source.velocity(drive,sign), b=path.end.velocity(drive,sign);
            if (a<=1e-9 || b<=1e-9) return STRIP_STOPPED;
            return flowState(b/(a*target()));
        }
    }

    static Workshop.State flowState(double flow) {
        return flow<.99-1e-12 ? PILEUP : flow>1.01+1e-12 ? TENSION : DUAL;
    }

    // Measure every span as a fraction of the SAME piece's volume. Adding raw
    // lengths would be wrong: the cross-section changes at each stand.
    private void advanceStrip(DriveNetwork drive,double dt,Workshop.Transfer transfer,double speed) {
        Station head=this;
        double used=0;
        while (head.outgoing!=null) {
            Bite b=head.outgoing;
            state=b.status(drive,direction);
            if (state!=DUAL) return;
            used+=b.fraction();
            head=b.path.end;
            speed=Math.min(speed,head.velocity(drive,direction)*b.stock().thickness()/piece.thickness());
        }
        double before=distance;
        distance+=dt*speed;
        StripPath next=head.path(direction);
        if (next==null) return;
        Workpiece stock=head.pass().output();
        double contact=used+next.spacing()/stock.length();
        if ((1-contact)*stock.length()<=1e-9 || distance+1e-12<contact*travel()) return;
        distance=Math.max(before,contact*travel());
        state=STRIP_WAIT;
        if (next.admit(transfer,direction,stock)) state=head.outgoing.status(drive,direction);
    }

    boolean reserved() { return incoming!=null; }
    private Deformation.Plan pass() { return reserved() ? incoming.downstream : plan; }
    private Workpiece input() { return reserved() ? incoming.stock() : piece; }
    private double elongation() { return piece.thickness()/plan.output().thickness(); }
    private StripPath path() { return path(direction); }
    private StripPath path(int sign) {
        StripPath path=sign>0 ? forward : backward;
        if (path==null) return null;
        Deformation.Plan p=pass();
        return p!=null && p.bites() && p.force()>0 && p.output().particleSize()==0
                && p.output().length()>path.spacing()+1e-9 ? path : null;
    }
    void bindStrips() {
        if (nip==null || nip.normal()!=Axis.Y) return;
        forward=StripPath.trace(this,1);
        backward=StripPath.trace(this,-1);
    }
    boolean intact() {
        if (occupied()) for (Bite b=outgoing;b!=null;b=b.path.end.outgoing)
            if (!b.path.equals(b.path.source.path(direction))) return false;
        return true;
    }
    void restoreStrip(int spans) {
        Station head=this;
        double used=0;
        for (int i=0;i<spans;i++) {
            StripPath path=head.path(direction);
            if (path==null) throw new IllegalArgumentException("Missing strip path");
            Workpiece stock=head.pass().output();
            used+=path.spacing()/stock.length();
            if (used>=1 || distance+1e-9<used*travel() || !path.admit(null,direction,stock))
                throw new IllegalArgumentException("Invalid strip reservation");
            head=path.end;
        }
    }
    Workshop.StripReading strip(DriveNetwork drive) {
        if (incoming==null && outgoing==null) return null;
        Station owner=this;
        while (owner.incoming!=null) owner=owner.incoming.path.source;
        Bite local=incoming==null ? outgoing : incoming;
        Bite focus=local;
        int count=0, pair=1;
        boolean fault=false;
        double passed=owner.distance/owner.travel(), consumed=0, volume=0;
        for (Bite b=owner.outgoing;b!=null;b=b.path.end.outgoing) {
            count++;
            passed-=b.fraction();
            volume+=b.path.spacing()*b.stock().width()*b.stock().thickness();
            if (b==local) consumed=Math.max(0,passed*b.stock().length());
            if (!fault) {
                if (b==local) pair=count;
                if (b.status(drive,owner.direction)!=DUAL) {
                    focus=b; pair=count; fault=true;
                }
            }
        }
        double a=focus.path.source.velocity(drive,owner.direction), b=focus.path.end.velocity(drive,owner.direction);
        return new Workshop.StripReading(owner.lane,local.path.end.lane,owner.state,local.stock(),local.path.spacing(),
                consumed,a>1e-9 ? b/a : 0,focus.target(),count+1,pair,volume);
    }
}
