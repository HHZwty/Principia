package industry.optics;

import industry.foundation.Axis;
import industry.foundation.Pos;

/** 有符号的格点面法向。光沿面法向的正方向离开元件，沿其反方向进入元件。 */
public enum Facing {
    POS_X(Axis.X, 1),
    NEG_X(Axis.X, -1),
    POS_Y(Axis.Y, 1),
    NEG_Y(Axis.Y, -1),
    POS_Z(Axis.Z, 1),
    NEG_Z(Axis.Z, -1);

    private final Axis axis;
    private final int sign;

    Facing(Axis axis, int sign) {
        this.axis = axis;
        this.sign = sign;
    }

    public Axis axis() {
        return axis;
    }

    public int sign() {
        return sign;
    }

    public Facing opposite() {
        return switch (this) {
            case POS_X -> NEG_X;
            case NEG_X -> POS_X;
            case POS_Y -> NEG_Y;
            case NEG_Y -> POS_Y;
            case POS_Z -> NEG_Z;
            case NEG_Z -> POS_Z;
        };
    }

    public Pos step(Pos from) {
        return switch (this) {
            case POS_X -> new Pos(from.x() + 1, from.y(), from.z());
            case NEG_X -> new Pos(from.x() - 1, from.y(), from.z());
            case POS_Y -> new Pos(from.x(), from.y() + 1, from.z());
            case NEG_Y -> new Pos(from.x(), from.y() - 1, from.z());
            case POS_Z -> new Pos(from.x(), from.y(), from.z() + 1);
            case NEG_Z -> new Pos(from.x(), from.y(), from.z() - 1);
        };
    }
}
