package industry.foundation;

import java.util.Objects;

/** 端口描述量的语义和单位，动态值保存在求解器、工位或采样器中。 */
public sealed interface Port permits Port.Rotation, Port.Material, Port.Signal {
    enum Domain { ROTATION, MATERIAL, SIGNAL }
    enum Direction { IN, OUT, BOTH }
    enum Geometry { AXLE, PITCH_CONTACT, FINE_PITCH, BELT_SURFACE, DRIVE_BELT, OPENING, POINT }
    enum Timing { CONTINUOUS, EVENT, SAMPLED }
    enum Quantity {
        ANGULAR_SPEED("rad/s"), TORQUE("N·m"), WORKPIECE("batch");
        private final String unit;
        Quantity(String unit) { this.unit = unit; }
        public String unit() { return unit; }
    }

    Domain domain();
    Direction direction();
    Geometry geometry();
    Timing timing();

    /** 轴线取世界坐标正向。轴端 factor 为相对部件参考轴的转速比。啮合使用齿数，带轮使用半径 m。 */
    record Rotation(Axis axis, Geometry geometry, double size, double factor) implements Port {
        public Rotation(Axis axis, Geometry geometry, double size) { this(axis,geometry,size,1); }
        public Rotation {
            Objects.requireNonNull(axis);
            boolean valid = switch (geometry) {
                case AXLE -> size == 0;
                case PITCH_CONTACT -> size >= 1 && size < 80 && size == Math.rint(size);
                case FINE_PITCH -> size == 30 || size == 60;
                case BELT_SURFACE, DRIVE_BELT -> size > 0 && size <= .5 && axis != Axis.Y;
                default -> false;
            };
            if (!valid || !(factor>0 && Double.isFinite(factor)) || (geometry!=Geometry.AXLE && factor!=1))
                throw new IllegalArgumentException("Invalid rotation port");
        }
        public Domain domain() { return Domain.ROTATION; }
        public Direction direction() { return Direction.BOTH; }
        public Timing timing() { return Timing.CONTINUOUS; }
        public Quantity effort() { return Quantity.TORQUE; }
        public Quantity flow() { return Quantity.ANGULAR_SPEED; }
    }

    /** 从通道锚点沿正宽度方向展开的开口。工件尺寸在交接时检查。 */
    record Material(double widthM, Direction direction) implements Port {
        public Material {
            Objects.requireNonNull(direction);
            if (!(widthM > 0 && Double.isFinite(widthM))) throw new IllegalArgumentException("width");
        }
        public Domain domain() { return Domain.MATERIAL; }
        public Geometry geometry() { return Geometry.OPENING; }
        public Timing timing() { return Timing.EVENT; }
        public Quantity quantity() { return Quantity.WORKPIECE; }
    }

    /** 输出提供瞬时值，采样周期属于输入端。信号不产生机械功率。 */
    record Signal(Quantity quantity, Direction direction, int periodTicks) implements Port {
        public Signal {
            Objects.requireNonNull(quantity);
            Objects.requireNonNull(direction);
            if (quantity == Quantity.WORKPIECE || direction == Direction.BOTH
                    || (direction == Direction.OUT ? periodTicks != 0 : periodTicks < 1))
                throw new IllegalArgumentException("Invalid signal port");
        }
        public Domain domain() { return Domain.SIGNAL; }
        public Geometry geometry() { return Geometry.POINT; }
        public Timing timing() { return direction == Direction.OUT ? Timing.CONTINUOUS : Timing.SAMPLED; }
    }
}
