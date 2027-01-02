package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

/** 一串同规格的同轴辊段。start 位于负轴端，supported 表示两端轴承均由机架支撑。 */
public record RollAssembly(Pos start, Axis axis, int length, double radius,
                           boolean toothed, boolean supported) {
    int first() {
        return start.coordinate(axis);
    }

    int endExclusive() {
        return first() + length;
    }
}
