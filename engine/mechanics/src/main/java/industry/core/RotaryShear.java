package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.util.Map;

/** Lower metering roll with fixed counterknife, one upper knife per revolution.
 * The clutch engages at the next knife index. No recipe or nominal speed ratio. */
final class RotaryShear {
    private static final double TURN = 2*Math.PI;
    private final DriveNetwork drive;
    private final Pos feed;
    final Pos knife;
    final boolean assembled;
    private final int forward;
    private final double radius;
    private double phase;
    // Only valid between advance and dispatch in the same tick. If blocked, disengage.
    private double excessAngle, excessFeed;

    RotaryShear(Map<Pos,Part> parts, DriveNetwork drive, Pos feed, Part roller) {
        this.drive=drive;
        this.feed=feed;
        knife=feed.offset(Axis.Y,1);
        Axis axis=roller.axis();
        forward=axis==Axis.X ? 1 : -1;
        radius=roller.radius();
        Part blade=parts.get(knife);
        assembled=blade!=null && blade.kind()==Kind.KNIFE_ROTOR && blade.axis()==axis
                && supported(parts,feed,axis) && supported(parts,knife,axis);
    }

    private static boolean supported(Map<Pos,Part> parts,Pos p,Axis axis) {
        return Geometry.hasSupport(parts,p.offset(axis,-1),axis) && Geometry.hasSupport(parts,p.offset(axis,1),axis);
    }

    boolean powered() { return assembled && drive.powered(feed) && drive.powered(knife); }
    boolean running(int direction) {
        return powered() && forward*direction*drive.speed(feed)>0 && forward*direction*drive.speed(knife)<0;
    }
    double pitchMm() {
        return powered() && drive.speed(feed)*drive.speed(knife)<0
                ? TURN*radius*1000*Math.abs(drive.speed(feed)/drive.speed(knife)) : 0;
    }
    double progress() { return phase/TURN; }
    double angle() { return phase; }
    boolean atCut() { return phase==TURN; }
    void restore(double radians) {
        if (!(radians>=0 && radians<=TURN)) throw new IllegalArgumentException("Invalid knife phase");
        phase=radians;
    }
    void disengage() { excessAngle=excessFeed=0; }
    double resume() {
        phase=excessAngle;
        return excessFeed;
    }

    // Integrate the two shafts separately. Split the boundary tick at the actual blade
    // crossing, so that changing RPM within a revolution changes only the remaining cut.
    double advance(double distance, int direction, double dt) {
        double angle=-forward*direction*drive.speed(knife)*dt;
        double travel=forward*direction*drive.speed(feed)*radius*dt;
        if (phase==0 && distance==0) {
            double before=-forward*direction*drive.angle(knife)-angle;
            double wait=(-before%TURN+TURN)%TURN;
            if (wait>TURN-1e-10) wait=0;
            if (angle<=wait) return 0;
            travel*=(angle-wait)/angle;
            angle-=wait;
        }
        if (phase+angle<TURN) {
            phase+=angle;
            return distance+travel;
        }
        double fraction=Math.min(1,(TURN-phase)/angle);
        excessAngle=angle*(1-fraction);
        excessFeed=travel*(1-fraction);
        phase=TURN;
        return distance+travel*fraction;
    }

    // Round only the head to one representable volume unit. Tail is the exact difference.
    static double cutAt(Workpiece piece,double distance) {
        double scale=1000*Math.max(1,Math.round(piece.thickness()*10000));
        return Math.round(distance*scale)/scale;
    }
}
