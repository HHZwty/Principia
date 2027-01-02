package industry.optics;

import industry.foundation.Axis;
import industry.foundation.Pos;
import java.util.Objects;
import java.util.OptionalDouble;

/** An ideal, 50% open encoder track. The detector samples the centre ray of a parallel beam. */
public record SlottedDisc(Pos hub, Axis axis, int slots, double innerM, double outerM) {
    public SlottedDisc {
        Objects.requireNonNull(hub);
        Objects.requireNonNull(axis);
        if (slots < 1 || !(innerM > 0 && outerM > innerM && Double.isFinite(outerM)))
            throw new IllegalArgumentException("Invalid encoder track");
    }

    /** Right-handed transverse basis: YZ for X, ZX for Y, XY for Z. */
    public double bearing(Pos sensor) {
        Axis u = switch (axis) { case X -> Axis.Y; case Y -> Axis.Z; case Z -> Axis.X; };
        Axis v = switch (axis) { case X -> Axis.Z; case Y -> Axis.X; case Z -> Axis.Y; };
        double x = (double) sensor.coordinate(u) - hub.coordinate(u);
        double y = (double) sensor.coordinate(v) - hub.coordinate(v);
        double r = Math.hypot(x, y);
        if (r < innerM || r > outerM) throw new IllegalArgumentException("Sensor misses encoder track");
        return Math.atan2(y, x);
    }

    /** Only light incident on the detector through the track counts. No change to the world's energy ledger. */
    public OptionalDouble illumination(OpticalWorld world, Pos sensor) {
        OpticalPart part = world.partsView().get(sensor);
        if (part == null || part.kind() != OpticalPart.Kind.SENSOR) return OptionalDouble.empty();
        bearing(sensor);
        int plane = hub.coordinate(axis);
        for (var ray : world.beams()) {
            if (ray.direction().axis() != axis || ray.outcome() != OpticalWorld.Outcome.TRANSMITTED
                    || !ray.hit().filter(sensor::equals).isPresent()) continue;
            int a = ray.from().coordinate(axis), b = sensor.coordinate(axis);
            if (Math.min(a, b) < plane && plane < Math.max(a, b))
                return OptionalDouble.of(ray.flux().total());
        }
        return OptionalDouble.empty();
    }

    /** Count opening edges over [start,end) in time, without iterating over slots or turns.
     * In increasing phase the opening is at an integer pitch, in reverse at half a pitch. */
    public long risingEdges(double startRad, double endRad, double bearingRad) {
        double scale = slots / (2 * Math.PI);
        double a = (startRad - bearingRad) * scale;
        double b = (endRad - bearingRad) * scale;
        return b >= a ? boundary(b) - boundary(a) : boundary(.5 - b) - boundary(.5 - a);
    }

    private static long boundary(double pitch) {
        if (!(Math.abs(pitch) < 0x1p45)) throw new IllegalArgumentException("Unresolvable phase");
        double nearest = Math.rint(pitch);
        // Suppress roundoff at a shared boundary, including accumulated angle integration error.
        return (long) (Math.abs(pitch - nearest) <= Math.min(1e-7, 32 * Math.ulp(Math.max(1, Math.abs(pitch))))
                ? nearest : Math.ceil(pitch));
    }
}
