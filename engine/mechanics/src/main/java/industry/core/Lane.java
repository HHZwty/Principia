package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

/** 物料占用的格点和行进轴，同一格可以有不同方向的辊隙。 */
public record Lane(Pos pos, Axis axis) {
    public Lane {
        java.util.Objects.requireNonNull(pos);
        java.util.Objects.requireNonNull(axis);
    }

    public static Lane of(Nip nip) {
        return new Lane(nip.anchor(), nip.feedAxis());
    }

    public Lane next(int direction) {
        if (direction != 1 && direction != -1) throw new IllegalArgumentException("方向取 ±1");
        return new Lane(pos.offset(axis, direction), axis);
    }
}
