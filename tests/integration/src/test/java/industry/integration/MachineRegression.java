package industry.integration;

import industry.core.*;
import industry.foundation.*;
import industry.foundation.MachineLayout.*;
import industry.optics.OpticalWorld;
import industry.runtime.MachineRuntime;
import industry.runtime.MachineRuntime.*;
import industry.runtime.SimulationScheduler;
import industry.runtime.SimulationScheduler.*;

import java.io.IOException;
import java.util.*;
import static industry.foundation.Axis.*;
import static industry.foundation.MachineLayout.Kind.*;
import static industry.runtime.MachineRuntime.State.*;

final class MachineRegression {
    private static final Pos ROLL = new Pos(30, 0, 4);
    private static final Pos MOTOR = new Pos(-32, 0, 4);
    private static final Lane LANE = new Lane(ROLL, Z);
    private static final Workpiece STOCK = Workpiece.steel(.1, .025, 1, 1050);
    private static final Member SENSOR = new Member("sensor", Set.of(new Pos(2, 4, 4)));
    private static final Channel SPEED = new Channel("mill", "roll", ROLL, X, 1, Channel.Quantity.ANGULAR_SPEED);
    private static final Link OBS = new Link("mill", "sensor", OBSERVE);
    private static final Link IO = new Link("sensor", "mill", BUFFER);
    private static final Binding<OpticalWorld> LIGHT = new Binding<>("sensor", OpticalWorld::restore,
            (world, previous) -> {}, world -> Map.of());
    private static final Binding<Workshop> MILL = new Binding<>("mill", Workshop::restore,
            (mill, frame) -> {
                if (frame.tick() == 300) check(mill.feed(LANE, 1, STOCK), "bite");
            }, mill -> Map.of(SPEED, mill.speed(ROLL)));

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void reject(Runnable operation) {
        try { operation.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted invalid layout");
    }

    private static Checkpoint at(long tick, Map<String, byte[]> states) {
        return new Checkpoint(new SignalFrame(tick, Map.of()), states);
    }

    private static void topology() throws IOException {
        var a = new Member("mill", Set.of(MOTOR));
        var b = new Member("remote", Set.of(new Pos(-1, 0, -17)));
        var ab = new Link("mill", "remote", STRONG);
        var bc = new Link("sensor", "remote", STRONG);
        var ac = new Link("sensor", "mill", STRONG);
        var nodes = Set.of(a, b, SENSOR);
        var chain = MachineRuntime.groups(new MachineLayout(nodes, Set.of(ab, bc)));
        check(chain.size() == 1 && chain.get(0).ids().equals(List.of("mill", "remote", "sensor")), "transitive");
        check(chain.equals(MachineRuntime.groups(new MachineLayout(nodes, Set.of(ac, bc, ab)))), "cycle");
        check(chain.get(0).chunks().contains(new Chunk(-1, -2)), "negative coordinates");
        check(MachineRuntime.groups(new MachineLayout(nodes, Set.of(ab, OBS))).size() == 2, "split");
        reject(() -> MachineRuntime.groups(new MachineLayout(Set.of(a), Set.of(ab))));
        reject(() -> MachineRuntime.groups(new MachineLayout(Set.of(a, new Member("mill", Set.of(ROLL))), Set.of())));

        var strong = new MachineLayout(Set.of(a, SENSOR), Set.of(ac));
        var start = at(0, Map.of("mill", new Workshop().snapshot(), "sensor", new OpticalWorld().snapshot()));
        boolean[] fail = {true};
        Binding<OpticalWorld> faulty = new Binding<>("sensor", OpticalWorld::restore, (world, frame) -> {
            if (fail[0]) throw new IllegalStateException("test failure");
        }, LIGHT.output());
        var joint = new SimulationScheduler(start, List.of(faulty, MILL));
        reject(() -> new MachineRuntime(new MachineLayout(strong.members(), Set.of(OBS)), List.of(joint)));
        var runtime = new MachineRuntime(strong, List.of(joint));
        check(runtime.tick(c -> c.x() != 0, g -> true).status().get("mill").state() == MISSING_CHUNKS, "strong pause");
        check(runtime.tick(c -> true, g -> true).status().get("mill").state() == FAILED, "joint failure");
        check(joint.checkpoint() == start, "partial commit");
        fail[0] = false;
        check(runtime.tick(c -> true, g -> true).status().get("sensor").tick() == 1, "joint retry");
    }

    static void run() throws IOException {
        topology();
        Workshop w = SchedulerRegression.mill(ROLL);
        for (int x = -31; x <= 27; x++) w.place(new Pos(x, 0, 4), Part.shaft(X));
        w.place(MOTOR, Part.motor(X, 3, 40000));
        for (int i = 0; i < 300; i++) w.tick();
        check(w.speed(ROLL) > 0 && Math.abs(w.speed(ROLL) - w.speed(MOTOR)) < 1e-9, "remote drive");
        var member = new Member("mill", w.partsView().keySet());
        var layout = new MachineLayout(Set.of(member, SENSOR), Set.of(IO, OBS));
        var mill = new SimulationScheduler(at(300, Map.of("mill", w.snapshot())), List.of(MILL));
        var optics = new SimulationScheduler(at(0, Map.of("sensor", new OpticalWorld().snapshot())), List.of(LIGHT));
        var runtime = new MachineRuntime(layout, List.of(optics, mill));
        var seen = new HashSet<Chunk>();
        var report = runtime.tick(c -> { check(seen.add(c), "duplicate probe"); return true; }, g -> true);
        check(seen.size() == 4 && report.observations().containsKey(OBS) && report.enabledTransfers().contains(IO), "live");
        check(report.observations().get(OBS).read(SPEED).orElseThrow() > 0, "missing sample");
        byte[] frozen = mill.checkpoint().state("mill");
        Workshop reference = Workshop.restore(frozen);
        double progress = reference.read(LANE).orElseThrow().progress();
        check(progress > 0 && progress < 1, "no live batch");
        for (int i = 0; i < 100; i++) {
            report = runtime.tick(c -> c.x() != -1, g -> { throw new AssertionError("unnecessary validation"); });
            check(report.status().get("mill").missing().equals(List.of(new Chunk(-1, 0))), "missing diagnostic");
            check(report.observations().isEmpty() && report.enabledTransfers().isEmpty(), "stale exchange");
        }
        check(optics.frame().tick() == 101 && Arrays.equals(frozen, mill.checkpoint().state("mill")), "isolation");
        report = runtime.tick(c -> true, g -> !g.ids().contains("mill"));
        check(report.status().get("mill").state() == STRUCTURE_CHANGED, "reload skipped structure check");
        var saved = new Checkpoint(mill.frame(), Map.of("mill", frozen));
        mill = new SimulationScheduler(saved, List.of(MILL));
        runtime = new MachineRuntime(layout, List.of(mill, optics));
        runtime.tick(c -> c.x() < -1 || c.x() > 0, g -> true);
        runtime.tick(c -> c.x() != 0, g -> true);
        check(mill.frame().tick() == 301, "partial restart");
        report = runtime.tick(c -> true, g -> !g.ids().contains("mill"));
        check(report.status().get("mill").state() == STRUCTURE_CHANGED, "resume without validation");
        runtime.tick(c -> true, g -> true);
        reference.tick();
        check(Arrays.equals(reference.snapshot(), mill.checkpoint().state("mill")), "offline catch-up");
        runtime.invalidate("sensor");
        report = runtime.tick(c -> true, g -> { throw new IllegalStateException("failed probe"); });
        check(report.status().get("sensor").state() == FAILED && report.status().get("mill").tick() == 303,
                "observer failure stalled provider");
        check(report.observations().isEmpty() && report.enabledTransfers().isEmpty(), "failed observer exchange");
        for (int i = 0; i < 300; i++) runtime.tick(c -> true, g -> true);
        w = Workshop.restore(mill.checkpoint().state("mill"));
        check(w.pendingOutputs().size() == 1, "wrong output count");
        var out = w.pendingOutputs().get(0);
        check(out.itemId().orElseThrow().equals("industry:steel_plate_20mm") && out.piece().massMg() == STOCK.massMg(), "grade");
        check(w.collect(out, 1).isPresent() && w.collect(out, 1).isEmpty(), "duplicate delivery");
        var expanded = new HashSet<>(member.positions());
        expanded.add(new Pos(32, 0, 4));
        var edited = new MachineLayout(Set.of(new Member("mill", expanded)), Set.of());
        runtime = new MachineRuntime(edited, List.of(mill));
        check(runtime.tick(c -> c.x() != 2, g -> true).status().get("mill").state() == MISSING_CHUNKS, "stale footprint");
        check(runtime.tick(c -> true, g -> true).status().get("mill").state() == RUNNING, "expanded layout blocked");
        check(runtime.tick(c -> c.x() != 2, g -> true).status().get("mill").state() == MISSING_CHUNKS, "expanded layout lost");
        System.out.println("PASS M2.10: topology, atomic retry, independent clocks, four-chunk mill restart and single delivery");
    }
}
