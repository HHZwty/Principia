package industry.foundation;

import java.util.Objects;

/** One spatial scalar output. Owner and port are stable within a simulation region. */
public record Channel(String owner, String port, Pos position, Axis axis, int side, Quantity quantity) {
    public enum Quantity {
        ANGLE("rad"), ANGULAR_SPEED("rad/s"), TORQUE("N·m"), POWER("W"), ENERGY("J"), RATIO("1");

        private final String unit;
        Quantity(String unit) { this.unit = unit; }
        public String unit() { return unit; }
    }

    public Channel {
        if (owner.isBlank() || port.isBlank()) throw new IllegalArgumentException("Empty endpoint");
        Objects.requireNonNull(position);
        Objects.requireNonNull(axis);
        Objects.requireNonNull(quantity);
        if (side != -1 && side != 1) throw new IllegalArgumentException("Expected signed face");
    }
}
