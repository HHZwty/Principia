package industry.runtime;

import industry.foundation.Channel;
import industry.foundation.Checkpointable;
import industry.foundation.SignalFrame;
import industry.foundation.SimulationStep;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * One single-threaded clock per coupled region. Only the last complete checkpoint is public.
 * Hooks are synchronous: never retain a solver reference or change the outside world in a hook.
 */
public final class SimulationScheduler {
    @FunctionalInterface
    public interface Input<S> {
        void apply(S solver, SignalFrame previous);
    }

    @FunctionalInterface
    public interface Output<S> {
        Map<Channel, Double> sample(S solver);
    }

    /** Immutable wiring, reusable for fresh runs and checkpoint recovery. */
    public record Binding<S extends Checkpointable>(String id, Checkpointable.Restore<S> restore,
                                                    Input<S> input, Output<S> output) {
        public Binding {
            if (id.isBlank()) throw new IllegalArgumentException("Empty solver id");
            Objects.requireNonNull(restore);
            Objects.requireNonNull(input);
            Objects.requireNonNull(output);
        }

        private Runner<S> open(Checkpoint checkpoint) throws IOException {
            S solver = restore.load(checkpoint.state(id));
            if (solver.ticks() != checkpoint.frame.tick())
                throw new IllegalArgumentException("Clock mismatch: " + id);
            return new Runner<>(this, solver);
        }
    }

    /** An immutable, reusable save point. Export both the frame and all solver states. */
    public static final class Checkpoint {
        private final SignalFrame frame;
        private final Map<String, byte[]> states;

        public Checkpoint(SignalFrame frame, Map<String, byte[]> states) {
            this.frame = Objects.requireNonNull(frame);
            var copy = new HashMap<String, byte[]>();
            states.forEach((id, bytes) -> copy.put(id, bytes.clone()));
            this.states = Map.copyOf(copy);
            for (Channel channel : frame.values().keySet())
                if (!this.states.containsKey(channel.owner()))
                    throw new IllegalArgumentException("Missing owner: " + channel.owner());
        }

        public SignalFrame frame() { return frame; }
        public Set<String> ids() { return states.keySet(); }
        public byte[] state(String id) {
            byte[] bytes = states.get(id);
            if (bytes == null) throw new IllegalArgumentException("Missing solver: " + id);
            return bytes.clone();
        }
    }

    private record Runner<S extends Checkpointable>(Binding<S> binding, S solver) {
        void stage(SimulationStep step, SignalFrame previous, Map<Channel, Double> next,
                   Map<String, byte[]> states) throws IOException {
            binding.input.apply(solver, previous);
            solver.advance(step);
            for (var sample : binding.output.sample(solver).entrySet()) {
                Channel channel = sample.getKey();
                if (!binding.id.equals(channel.owner()))
                    throw new IllegalArgumentException("Foreign output: " + channel);
                if (next.putIfAbsent(channel, Objects.requireNonNull(sample.getValue())) != null)
                    throw new IllegalArgumentException("Duplicate output: " + channel);
            }
            states.put(binding.id, solver.snapshot());
            if (solver.ticks() != step.endTick())
                throw new IllegalStateException("Hook changed clock: " + binding.id);
        }
    }

    private final List<Binding<?>> bindings;
    private List<Runner<?>> working;
    // Readers may retain one published checkpoint across a concurrent advance.
    private volatile Checkpoint committed;
    private boolean advancing;

    public SimulationScheduler(Checkpoint initial, List<Binding<?>> participants) throws IOException {
        var ordered = new TreeMap<String, Binding<?>>();
        for (var binding : participants)
            if (ordered.putIfAbsent(binding.id, binding) != null)
                throw new IllegalArgumentException("Duplicate solver: " + binding.id);
        if (ordered.isEmpty() || !ordered.keySet().equals(initial.ids()))
            throw new IllegalArgumentException("Checkpoint participants do not match");
        bindings = List.copyOf(ordered.values());
        committed = initial;
        working = open();
    }

    private List<Runner<?>> open() throws IOException {
        var runners = new ArrayList<Runner<?>>();
        for (var binding : bindings) runners.add(binding.open(committed));
        return List.copyOf(runners);
    }

    public Checkpoint checkpoint() { return committed; }
    public SignalFrame frame() { return committed.frame; }

    public synchronized SignalFrame advance(SimulationStep step) throws IOException {
        if (advancing) throw new IllegalStateException("Recursive simulation step");
        SignalFrame previous = frame();
        if (step.startTick() != previous.tick())
            throw new IllegalStateException("Expected tick " + previous.tick());
        advancing = true;
        try {
            // Reuse live solvers on success. A failed attempt is never reused, even on retry.
            if (working == null) working = open();
            var next = new HashMap<Channel, Double>();
            var states = new HashMap<String, byte[]>();
            for (var runner : working) runner.stage(step, previous, next, states);
            var result = new SignalFrame(step.endTick(), next);
            committed = new Checkpoint(result, states);
            return result;
        } finally {
            if (committed.frame == previous) working = null;
            advancing = false;
        }
    }
}
