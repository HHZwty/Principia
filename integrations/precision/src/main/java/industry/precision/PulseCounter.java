package industry.precision;

import industry.foundation.SimulationStep;
import java.util.OptionalDouble;

/** Unsigned, non-overlapping gate counter. No shaft or optical world access. */
public record PulseCounter(int slots, int windowTicks, int elapsed, long pending, long lastCount) {
    public enum Status { ACQUIRING, SIGNAL, NO_PULSES }

    public PulseCounter(int slots, int windowTicks) {
        this(slots, windowTicks, 0, 0, -1);
    }

    public PulseCounter {
        if (slots <= 0 || windowTicks <= 0 || elapsed < 0 || elapsed >= windowTicks
                || pending < 0 || lastCount < -1 || (elapsed == 0 && pending != 0))
            throw new IllegalArgumentException("Invalid pulse counter");
    }

    public PulseCounter sample(long pulses) {
        if (pulses < 0) throw new IllegalArgumentException("Negative pulse count");
        long total = Math.addExact(pending, pulses);
        return elapsed + 1 == windowTicks
                ? new PulseCounter(slots, windowTicks, 0, 0, total)
                : new PulseCounter(slots, windowTicks, elapsed + 1, total, lastCount);
    }

    public Status status() {
        return lastCount < 0 ? Status.ACQUIRING : lastCount == 0 ? Status.NO_PULSES : Status.SIGNAL;
    }

    public OptionalDouble rpm() {
        return lastCount <= 0 ? OptionalDouble.empty()
                : OptionalDouble.of(60.0 * lastCount * SimulationStep.TICKS_PER_SECOND / slots / windowTicks);
    }
}
