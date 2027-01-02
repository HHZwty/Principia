package industry.integration;

import industry.core.Lane;
import industry.core.Workpiece;
import industry.core.Workshop;
import industry.foundation.*;
import industry.optics.*;
import industry.precision.OpticalTachometer;
import industry.precision.PulseCounter;
import industry.runtime.SimulationScheduler;
import industry.runtime.SimulationScheduler.Binding;
import industry.runtime.SimulationScheduler.Checkpoint;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static industry.foundation.Axis.*;

final class TachometerRegression {
    private static final Pos HUB = new Pos(0, 0, 0);
    private static final Pos SOURCE = new Pos(-2, 0, 1);
    private static final Pos SENSOR = new Pos(2, 0, 1);
    private static final double TAU = 2 * Math.PI;
    private static final SlottedDisc DISC = new SlottedDisc(HUB, X, 6, .8, 1.2);

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    private static void constant(int rpm, int ticks) {
        PulseCounter counter = new PulseCounter(6, ticks);
        double phase = 0;
        long count = 0;
        for (int n = 0; n < ticks; n++) {
            double next = phase + rpm * TAU / 1200;
            long edges = DISC.risingEdges(phase, next, 0);
            if (Math.abs(rpm) == 600) check(edges == 3, "three pulses within one step");
            counter = counter.sample(edges);
            count += edges;
            phase = next;
        }
        check(count == 60 && counter.rpm().orElseThrow() == Math.abs(rpm), "calibration " + rpm);
        for (int i = 0; i < ticks; i++) counter = counter.sample(0);
        check(counter.rpm().isEmpty() && counter.status() == PulseCounter.Status.NO_PULSES, "stopped");
    }

    private static OpticalWorld beam(Pos from, Pos to) {
        OpticalWorld world = new OpticalWorld(16, new Pos(-8,-8,-8), new Pos(8,8,8));
        world.place(from, OpticalPart.source(Facing.POS_X, Spectrum.of(0, 100, 0, 0)));
        world.place(to, OpticalPart.sensor(Facing.NEG_X, Spectrum.ZERO, 1));
        return world;
    }

    private static void geometry() {
        check(DISC.bearing(SENSOR) == Math.PI / 2, "azimuth");
        check(DISC.risingEdges(-.1, 0, 0) == 0 && DISC.risingEdges(0, .1, 0) == 1, "half-open");
        check(DISC.risingEdges(0, 0, 0) == 0, "zero travel");
        check(DISC.risingEdges(.1, -.1, 0) == 0, "reverse closing edge");
        check(DISC.risingEdges(.6, .4, 0) == 1, "reverse opening edge");
        OpticalWorld world = beam(SOURCE, SENSOR);
        world.tick();
        check(DISC.illumination(world, SENSOR).orElseThrow() == 100, "dark detector");
        world.place(new Pos(-1,0,1), OpticalPart.absorber(500));
        world.tick();
        check(DISC.illumination(world, SENSOR).isEmpty(), "occluded");
        OpticalWorld bypass = beam(SENSOR.offset(X,-1), SENSOR);
        bypass.tick();
        check(DISC.illumination(bypass, SENSOR).isEmpty(), "source behind disc");
    }

    private static void line() throws IOException {
        // A finer track resolves a short bite on the low-speed M1 mill.
        var disc = new SlottedDisc(HUB, X, 120, .8, 1.2);
        var meter = new OpticalTachometer("meter", "mill", "laser", disc, SENSOR, 10);
        var initial = new Checkpoint(new SignalFrame(0, Map.of()), Map.of(
                "mill", SchedulerRegression.mill().snapshot(), "laser", beam(SOURCE, SENSOR).snapshot(),
                "meter", meter.initial(0)));
        Binding<Workshop> mill = new Binding<>("mill", Workshop::restore, (w, frame) -> {
            if (frame.tick() == 31)
                check(w.feed(new Lane(HUB, Z), 1, Workpiece.steel(.1, .025, 1, 1050)), "feed");
        }, w -> w.ticks() == 90 ? Map.of() : meter.motion(w));
        Binding<OpticalWorld> laser = new Binding<>("laser", OpticalWorld::restore,
                (w, frame) -> w.setSourceLevel(SOURCE, frame.tick() == 74 ? 0 : 1),
                w -> w.ticks() >= 105 && w.ticks() < 110 ? Map.of() : meter.illumination(w));
        var forward = List.<Binding<?>>of(mill, laser, meter.binding());
        var reverse = List.<Binding<?>>of(meter.binding(), laser, mill);
        var a = new SimulationScheduler(initial, forward);
        var b = new SimulationScheduler(initial, reverse);
        double angle = 0, before = 0, loaded = 0, recovered = 0;
        for (int n = 0; n <= 120; n++) {
            // Only the test oracle reads the mechanical reference at the same boundary.
            var shaft = Workshop.restore(a.checkpoint().state("mill"));
            var step = new SimulationStep(n);
            SignalFrame out = a.advance(step);
            check(out.equals(b.advance(step)), "registration order");
            var reading = meter.read(a.checkpoint());
            check(reading.throughTick() == n && reading.equals(meter.read(b.checkpoint())), "timestamp");
            for (String id : initial.ids())
                check(Arrays.equals(a.checkpoint().state(id), b.checkpoint().state(id)), "restart " + id);
            if (n == 36 || n == 41 || n == 75 || n == 107) b = new SimulationScheduler(b.checkpoint(), reverse);
            if (n >= 1 && n <= 71 && (n - 1) % 10 == 0) {
                if (n != 1) {
                    double expected = Math.abs(shaft.angle(HUB) - angle) / TAU * 120;
                    double rpm = reading.rpm().orElseThrow();
                    check(Math.abs(rpm - expected) <= 1.000001, "angular reference");
                    check(Math.abs(out.read(meter.measured()).orElseThrow() - rpm * TAU / 60) < 1e-9, "units");
                    if (n == 31) before = rpm;
                    if (n == 41) loaded = rpm;
                    if (n == 71) recovered = rpm;
                }
                angle = shaft.angle(HUB);
            }
            if (n == 75 || n == 76 || n == 90 || n == 91 || (n >= 105 && n <= 110)) {
                check(reading.edges() == 0 && reading.rpm().isEmpty(), "gap produced a pulse");
                check(out.read(meter.measured()).isEmpty(), "stale measurement");
            }
            if (n == 86 || n == 101 || n == 120) check(reading.rpm().isPresent(), "failed to reacquire");
        }
        var moved = new OpticalTachometer("meter", "mill", "laser",
                new SlottedDisc(HUB.offset(X, 1), X, 120, .8, 1.2), SENSOR, 10);
        try {
            moved.read(a.checkpoint());
            throw new AssertionError("accepted phase from a different shaft");
        } catch (IOException expected) {
            check("Incompatible tachometer".equals(expected.getMessage()), "wiring mismatch");
        }
        check(loaded < before && Math.abs(before - recovered) <= 1, "bite and recovery");
        System.out.println("PASS optical RPM: +/-120 and +/-600, bite " + before + " -> " + loaded
                + " -> " + recovered + ", darkness, disc removal, detector unload, rewiring, restart and order");
    }

    static void run() throws IOException {
        constant(120, 100);
        constant(-120, 100);
        constant(600, 20);
        constant(-600, 20);
        geometry();
        line();
    }
}
