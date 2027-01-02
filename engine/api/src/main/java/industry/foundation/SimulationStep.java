package industry.foundation;

/** Fixed simulation interval [startTick, endTick). One block spans one metre. */
public record SimulationStep(long startTick) {
    public static final int TICKS_PER_SECOND = 20;
    public static final double SECONDS = 1.0 / TICKS_PER_SECOND;

    public SimulationStep {
        if (startTick < 0 || startTick == Long.MAX_VALUE)
            throw new IllegalArgumentException("Invalid simulation tick: " + startTick);
    }

    public long endTick() { return startTick + 1; }
}
