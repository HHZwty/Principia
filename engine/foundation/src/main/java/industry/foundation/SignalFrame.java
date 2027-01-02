package industry.foundation;

import java.util.Map;
import java.util.OptionalDouble;

/** Boundary samples, readable during [tick, tick+1). Omitted outputs expire immediately. */
public record SignalFrame(long tick, Map<Channel, Double> values) {
    public SignalFrame {
        if (tick < 0) throw new IllegalArgumentException("Negative time");
        values = Map.copyOf(values);
        for (double value : values.values())
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite signal");
    }

    public OptionalDouble read(Channel channel) {
        Double value = values.get(channel);
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
    }
}
