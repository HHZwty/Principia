package industry.integration;

import industry.core.*;
import industry.foundation.*;
import industry.optics.*;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static industry.foundation.Axis.*;
import static industry.foundation.Channel.Quantity.*;
import industry.runtime.SimulationScheduler;
import static industry.runtime.SimulationScheduler.*;

/** Pure Java rig. A shaft drives a dimmer; the detector enables one scheduled feed. */
public final class SchedulerRegression {
    private static final Pos ROOT = new Pos(0, 0, 0);
    private static final Pos SOURCE = new Pos(0, 4, 0);
    private static final Pos SENSOR = SOURCE.offset(X, 1);
    private static final Channel SPEED = new Channel("mill", "shaft", ROOT, X, 1, ANGULAR_SPEED);
    private static final Channel LIGHT = new Channel("optics", "sensor", SENSOR, X, -1, POWER);
    private static final Lane ENTRY = new Lane(ROOT, Z);

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    static Workshop mill() {
        return mill(ROOT);
    }

    static Workshop mill(Pos root) {
        Workshop mill = new Workshop();
        for (int y = 0; y < 2; y++) {
            Pos p = root.offset(Y, y);
            mill.place(p, Part.roll(X, .49, false));
            for (int side : new int[]{-1, 1}) {
                Pos support = p.offset(X, side);
                mill.place(support, Part.bearing(X));
                mill.place(support.offset(Z, -1), Part.frame());
            }
            mill.place(p.offset(X, -2), Part.gear(X, 40));
        }
        mill.place(root.offset(X, -3), Part.motor(X, 3, 40000));
        return mill;
    }

    private static Checkpoint initial() throws IOException {
        Workshop mill = mill();
        OpticalWorld optics = new OpticalWorld(16, new Pos(-4,-4,-4), new Pos(8,8,8));
        optics.place(SOURCE, OpticalPart.source(Facing.POS_X, Spectrum.of(0,100,0,0)));
        optics.place(SENSOR, OpticalPart.sensor(Facing.NEG_X, Spectrum.ZERO, 1));
        optics.place(SOURCE.offset(X,2), OpticalPart.absorber(500));
        return new Checkpoint(new SignalFrame(0, Map.of()),
                Map.of("mill", mill.snapshot(), "optics", optics.snapshot()));
    }

    private static final Binding<Workshop> MILL = new Binding<>("mill", Workshop::restore,
            (mill, frame) -> {
                if (frame.tick() == 30 && frame.read(LIGHT).orElse(0) > 0)
                    check(mill.feed(ENTRY, 1, Workpiece.steel(.1,.025,1,1050)), "feed");
            }, mill -> Map.of(SPEED, mill.speed(ROOT)));

    private static final Binding<OpticalWorld> OPTICS = new Binding<>("optics", OpticalWorld::restore,
            (world, frame) -> check(world.setSourceLevel(SOURCE, level(frame)), "source"),
            world -> Map.of(LIGHT, world.read(SENSOR).orElseThrow().sample().orElseThrow().measured().total()));

    private static double level(SignalFrame frame) {
        return Math.min(1, Math.abs(frame.read(SPEED).orElse(0)) / 3);
    }

    private static void same(Checkpoint a, Checkpoint b) {
        check(a.frame().equals(b.frame()), "signal mismatch at " + a.frame().tick());
        for (String id : a.ids()) check(Arrays.equals(a.state(id), b.state(id)), "divergence: " + id);
    }

    @FunctionalInterface
    private interface Attempt { void run() throws IOException; }

    private static void reject(Attempt attempt) throws IOException {
        try {
            attempt.run();
            throw new AssertionError("Invalid operation succeeded");
        } catch (IllegalArgumentException | IllegalStateException expected) {
            // Expected rejection. Callers independently verify committed state.
        }
    }

    private static void replay(Checkpoint start) throws IOException {
        var a = new SimulationScheduler(start, List.of(MILL, OPTICS));
        var b = new SimulationScheduler(start, List.of(OPTICS, MILL));
        boolean[] fail = {true};
        Binding<OpticalWorld> faulty = new Binding<>("optics", OpticalWorld::restore, OPTICS.input(), w -> {
            if (w.ticks() == 31 && fail[0]) {
                fail[0] = false;
                throw new IllegalStateException("Injected post-feed failure");
            }
            return OPTICS.output().sample(w);
        });
        var retry = new SimulationScheduler(start, List.of(MILL, faulty));
        for (int n = 0; n < 100; n++) {
            var step = new SimulationStep(n);
            SignalFrame previous = a.frame();
            SignalFrame next = a.advance(step);
            check(next.tick() == n+1, "clock");
            check(Math.abs(next.read(LIGHT).orElseThrow() - 100 * level(previous)) < 1e-9, "same-step leak");
            if (n == 30) {
                Checkpoint before = retry.checkpoint();
                reject(() -> retry.advance(step));
                check(before == retry.checkpoint(), "partial commit");
                same(before, b.checkpoint());
            }
            retry.advance(step);
            b.advance(step);
            same(a.checkpoint(), b.checkpoint());
            same(a.checkpoint(), retry.checkpoint());
            if (n == 39) b = new SimulationScheduler(b.checkpoint(), List.of(MILL, OPTICS));
        }
        var products = Workshop.restore(a.checkpoint().state("mill")).pendingOutputs();
        check(products.size() == 1 && products.get(0).piece().length() == 1.25, "expected one rolled plate");
    }

    private static void boundaries(Checkpoint start) throws IOException {
        reject(() -> new SimulationScheduler(start, List.of(MILL, MILL, OPTICS)));
        reject(() -> new SimulationScheduler(start, List.of(MILL)));
        reject(() -> new SignalFrame(1, Map.of(SPEED, Double.NaN)));
        reject(() -> new Channel("mill", "shaft", ROOT, X, 0, POWER));
        byte[] bytes = start.state("mill");
        var single = new Checkpoint(start.frame(), Map.of("mill", bytes));
        bytes[0]++;
        single.state("mill")[1]++;
        var rig = new SimulationScheduler(single, List.of(MILL));
        reject(() -> rig.advance(new SimulationStep(1)));
        check(rig.checkpoint() == single, "skipped tick");
        var first = rig.advance(new SimulationStep(0));
        check(first.read(LIGHT).isEmpty(), "missing optics");
        reject(() -> rig.advance(new SimulationStep(0)));
        reject(() -> new SimulationScheduler(new Checkpoint(first, Map.of("mill", start.state("mill"))), List.of(MILL)));
        var foreign = new Binding<>("mill", Workshop::restore, MILL.input(), w -> Map.of(LIGHT, 1.0));
        var invalid = new SimulationScheduler(single, List.of(foreign));
        reject(() -> invalid.advance(new SimulationStep(0)));
        check(invalid.checkpoint() == single, "foreign output committed");
        var recursive = new SimulationScheduler[1];
        var reentrant = new Binding<>("mill", Workshop::restore, (w, frame) -> {
            try {
                recursive[0].advance(new SimulationStep(frame.tick()));
            } catch (IOException failure) {
                throw new AssertionError(failure);
            }
        }, MILL.output());
        recursive[0] = new SimulationScheduler(single, List.of(reentrant));
        reject(() -> recursive[0].advance(new SimulationStep(0)));
        check(recursive[0].checkpoint() == single, "recursive commit");

        var buffer = new HashMap<Channel, Double>();
        var intermittent = new Binding<>("mill", Workshop::restore, MILL.input(), w -> {
            if (w.ticks() == 1) buffer.put(SPEED, 0.0);
            return buffer;
        });
        var pulses = new SimulationScheduler(single, List.of(intermittent));
        SignalFrame old = pulses.advance(new SimulationStep(0));
        buffer.clear();
        check(old.read(SPEED).orElseThrow() == 0, "zero lost or aliased");
        check(pulses.advance(new SimulationStep(1)).read(SPEED).isEmpty(), "stale output");
    }

    // Same 100-step scene on every pass. Exclude construction, include frame and checkpoint costs.
    private static void benchmark(Checkpoint start) throws IOException {
        long[] elapsed = new long[30];
        int bytes = 0;
        for (int pass = -10; pass < elapsed.length; pass++) {
            var rig = new SimulationScheduler(start, List.of(MILL, OPTICS));
            long begin = System.nanoTime();
            for (int tick = 0; tick < 100; tick++) rig.advance(new SimulationStep(tick));
            long duration = System.nanoTime() - begin;
            if (pass >= 0) elapsed[pass] = duration;
            bytes = rig.checkpoint().state("mill").length + rig.checkpoint().state("optics").length;
        }
        Arrays.sort(elapsed);
        System.out.printf(java.util.Locale.ROOT,
                "M2.5 30x100 steps, batch mean us/step p50=%.3f p95=%.3f, final solver bytes=%d%n",
                elapsed[14] / 100000.0, elapsed[28] / 100000.0, bytes);
    }

    public static void main(String[] args) throws IOException {
        Checkpoint start = initial();
        if (args.length == 1 && args[0].equals("bench")) {
            benchmark(start);
            return;
        }
        MachineRegression.run();
        boundaries(start);
        replay(start);
        TachometerRegression.run();
        System.out.println("PASS scheduler: isolated frames, rollback/retry, ownership, expiry, 100-step replay");
    }
}
