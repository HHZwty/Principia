package industry.foundation;

import java.io.IOException;

/** Snapshot at a committed boundary. Must include all persistent state needed for the next step. */
public interface Checkpointable extends Simulation {
    byte[] snapshot() throws IOException;

    @FunctionalInterface
    interface Restore<S extends Checkpointable> {
        S load(byte[] snapshot) throws IOException;
    }
}
