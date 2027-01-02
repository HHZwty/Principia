package industry.foundation;

/** Local simulation clock. A paused region keeps its own time, independent of world time. */
public interface Simulation {
    long ticks();
    void tick();

    default void advance(SimulationStep interval) {
        if (interval.startTick() != ticks())
            throw new IllegalStateException("Expected tick " + ticks() + ", got " + interval.startTick());
        tick();
        if (ticks() != interval.endTick())
            throw new IllegalStateException("Solver did not advance exactly one step");
    }
}
