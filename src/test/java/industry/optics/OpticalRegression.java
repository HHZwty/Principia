package industry.optics;

import industry.core.Pos;

import static industry.optics.Facing.NEG_Y;
import static industry.optics.Facing.NEG_X;
import static industry.optics.Facing.NEG_Z;
import static industry.optics.Facing.POS_X;
import static industry.optics.Facing.POS_Y;

public final class OpticalRegression {
    private static int passed;

    private OpticalRegression() {}

    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static void near(double actual, double expected) {
        near(actual, expected, "value");
    }

    private static void near(double actual, double expected, String detail) {
        if (Math.abs(actual - expected) > 1e-9 * Math.max(1, Math.abs(expected))) {
            throw new AssertionError(detail + ": " + actual + " != " + expected);
        }
    }

    private static void run(String name, Runnable test) {
        try {
            test.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (RuntimeException | AssertionError failure) {
            throw new AssertionError("FAIL " + name, failure);
        }
    }

    private static Pos p(int x, int y, int z) {
        return new Pos(x, y, z);
    }

    private static void ticks(OpticalWorld world, int count) {
        for (int i = 0; i < count; i++) world.tick();
    }

    private static OpticalWorld.Reading reading(OpticalWorld world, Pos pos) {
        return world.read(pos).orElseThrow();
    }

    private static void conserved(OpticalWorld world) {
        check(world.balance().conserved(1e-9), "balance " + world.balance());
    }

    public static void main(String[] args) {
        run("spectrum", () -> {
            Spectrum s = Spectrum.of(1, 2, 3, 4);
            near(s.total(), 10);
            check(s.times(2).equals(Spectrum.of(2, 4, 6, 8)), "times");
            check(s.remaining(Spectrum.of(0, 5, 0, 0)).equals(Spectrum.of(1, 0, 3, 4)), "remaining");
            check(Spectrum.ONE.remaining(Spectrum.fill(.25)).equals(Spectrum.fill(.75)), "complement");
            boolean rejected = false;
            try {
                new Spectrum(0, -1, 0, 0);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "negative band accepted");
        });

        run("source-absorber-heat", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), sink = p(2, 0, 0);
            Spectrum emission = Spectrum.of(10, 20, 30, 40);
            w.place(source, OpticalPart.source(POS_X, emission));
            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            var r = reading(w, sink);
            check(r.state() == OpticalWorld.State.LIT, "sink state " + r.state());
            check(r.incident().equals(emission), "incident " + r.incident());
            check(r.absorbed().equals(emission), "absorbed " + r.absorbed());
            near(r.storedJ(), 5);
            near(w.temperatureC(sink), 20.005);
            conserved(w);
            check(w.beams().size() == 1, "beam count " + w.beams());
            check(w.beams().get(0).outcome() == OpticalWorld.Outcome.TRANSMITTED, "beam outcome");

            check(w.setSourceLevel(source, 0), "level refused");
            w.tick();
            check(reading(w, sink).state() == OpticalWorld.State.DARK, "sink after off");
            check(reading(w, source).state() == OpticalWorld.State.OFF, "source after off");
            near(reading(w, sink).storedJ(), 5);
            conserved(w);

            check(w.setSourceLevel(source, .5), "level refused");
            w.tick();
            near(reading(w, sink).incident().total(), 50);
            near(reading(w, sink).storedJ(), 7.5);
            conserved(w);
        });

        run("mirror", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), mirror = p(1, 0, 0), sink = p(1, 1, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(mirror, OpticalPart.mirror(NEG_X, POS_Y, .9));
            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            check(reading(w, sink).incident().equals(Spectrum.of(0, 90, 0, 0)), "mirror target");
            near(reading(w, mirror).absorbed().total(), 10);
            near(reading(w, mirror).outgoing().total(), 90);
            conserved(w);

            OpticalWorld blocked = new OpticalWorld();
            blocked.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            blocked.place(mirror, OpticalPart.mirror(NEG_X, POS_Y, 0));
            blocked.place(sink, OpticalPart.absorber(1000));
            blocked.tick();
            near(reading(blocked, mirror).absorbed().total(), 100);
            near(reading(blocked, sink).incident().total(), 0);
            conserved(blocked);
        });

        run("retro-mirror", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), mirror = p(1, 0, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(mirror, OpticalPart.mirror(NEG_X, NEG_X, .8));
            w.tick();
            near(reading(w, mirror).incident().total(), 100);
            near(reading(w, mirror).outgoing().total(), 80);
            near(reading(w, mirror).absorbed().total(), 20);
            near(w.balance().blocked().total(), 80);
            conserved(w);
        });

        run("filter", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), filter = p(1, 0, 0), sink = p(2, 0, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(10, 20, 30, 40)));
            w.place(filter, OpticalPart.filter(NEG_X, Spectrum.of(.5, 0, 1, .25)));
            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            check(reading(w, sink).incident().equals(Spectrum.of(5, 0, 30, 10)), "filtered");
            check(reading(w, filter).absorbed().equals(Spectrum.of(5, 20, 0, 30)), "filter loss");
            near(reading(w, sink).incident().total(), 45);
            conserved(w);
        });

        run("splitter", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), splitter = p(1, 0, 0);
            Pos straight = p(2, 0, 0), turned = p(1, 1, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(splitter, OpticalPart.splitter(NEG_X, POS_Y, .5));
            w.place(straight, OpticalPart.absorber(1000));
            w.place(turned, OpticalPart.absorber(1000));
            w.tick();
            near(reading(w, straight).incident().total(), 50);
            near(reading(w, turned).incident().total(), 50);
            near(reading(w, splitter).absorbed().total(), 0);
            conserved(w);
        });

        run("sensor-sampling", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), sensor = p(1, 0, 0), sink = p(2, 0, 0);
            Spectrum emission = Spectrum.of(10, 20, 30, 40);
            w.place(source, OpticalPart.source(POS_X, emission));
            w.place(sensor, OpticalPart.sensor(NEG_X, Spectrum.ZERO, 4));
            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            var r = reading(w, sensor);
            check(r.absorbed().isZero(), "read-only sensor absorbed " + r.absorbed());
            check(reading(w, sink).incident().equals(emission), "sensor depleted beam");
            var sample = r.sample().orElseThrow();
            check(sample.tick() == 1, "first sample tick " + sample.tick());
            check(sample.measured().equals(emission), "sample " + sample.measured());
            ticks(w, 3);
            check(reading(w, sensor).sample().orElseThrow().tick() == 1, "sampled early");
            w.tick();
            check(reading(w, sensor).sample().orElseThrow().tick() == 5, "not sampled on period");
            conserved(w);

            OpticalWorld coupled = new OpticalWorld();
            coupled.place(source, OpticalPart.source(POS_X, emission));
            coupled.place(sensor, OpticalPart.sensor(NEG_X, Spectrum.fill(.5), 1));
            coupled.place(sink, OpticalPart.absorber(1000));
            coupled.tick();
            near(reading(coupled, sensor).absorbed().total(), 50);
            near(reading(coupled, sink).incident().total(), 50);
            check(reading(coupled, sensor).sample().orElseThrow().measured().equals(emission),
                    "sample should report incident beam");
            conserved(coupled);
        });

        run("processor-capability", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), head = p(1, 0, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(head, OpticalPart.processor(new OpticalCapability("cut", 50, 2.5)));
            check(w.setSourceLevel(source, .25), "level refused");
            w.tick();
            var low = reading(w, head);
            check(low.state() == OpticalWorld.State.BELOW_CAPABILITY, "low state " + low.state());
            near(low.storedJ(), 0);
            check(!low.ready(), "ready at low power");
            conserved(w);

            check(w.setSourceLevel(source, 1), "level refused");
            w.tick();
            var ok = reading(w, head);
            check(ok.state() == OpticalWorld.State.LIT, "lit state " + ok.state());
            near(ok.storedJ(), 5);
            check(ok.ready(), "not ready after dose");
            conserved(w);
        });

        run("multi-source-and-removal", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos a = p(0, 0, 0), sink = p(1, 0, 0), b = p(2, 0, 0);
            w.place(a, OpticalPart.source(POS_X, Spectrum.of(0, 40, 0, 0)));
            w.place(b, OpticalPart.source(NEG_X, Spectrum.of(0, 60, 0, 0)));
            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            near(reading(w, sink).incident().total(), 100);
            conserved(w);

            w.remove(sink);
            w.tick();
            check(w.read(sink).isEmpty(), "removed part still readable");
            conserved(w);
            check(w.balance().blocked().total() + w.balance().escaped().total() > 0, "no loss ledger");

            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            near(reading(w, sink).incident().total(), 100);
            near(reading(w, sink).storedJ(), 5);
            conserved(w);
        });

        run("blocked-and-escaped", () -> {
            OpticalWorld blocked = new OpticalWorld();
            Pos source = p(0, 0, 0);
            blocked.place(source, OpticalPart.source(POS_X, Spectrum.of(10, 20, 30, 40)));
            blocked.place(p(1, 0, 0), OpticalPart.filter(NEG_Z, Spectrum.fill(1)));
            blocked.tick();
            check(blocked.balance().blocked().total() == 100, "blocked " + blocked.balance());
            check(reading(blocked, p(1, 0, 0)).state() == OpticalWorld.State.DARK, "blocked part lit");
            conserved(blocked);

            OpticalWorld escaped = new OpticalWorld(8);
            escaped.place(source, OpticalPart.source(POS_X, Spectrum.of(10, 20, 30, 40)));
            escaped.tick();
            check(escaped.balance().escaped().total() == 100, "escaped " + escaped.balance());
            check(escaped.beams().get(0).outcome() == OpticalWorld.Outcome.ESCAPED, "escape outcome");
            check(escaped.beams().get(0).distance() == 8, "range distance");
            conserved(escaped);
        });

        run("lossy-loop", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, -1, 0);
            Pos p0 = p(0, 0, 0), p1 = p(2, 0, 0), p2 = p(2, 2, 0), p3 = p(0, 2, 0);
            w.place(source, OpticalPart.source(POS_Y, Spectrum.of(0, 0, 0, 50)));
            w.place(p0, OpticalPart.splitter(POS_Y, POS_X, .5));
            w.place(p1, OpticalPart.mirror(NEG_X, POS_Y, 1));
            w.place(p2, OpticalPart.mirror(NEG_Y, NEG_X, 1));
            w.place(p3, OpticalPart.mirror(POS_X, NEG_Y, 1));
            w.tick();
            near(reading(w, p1).incident().total(), 100);
            check(reading(w, p1).state() == OpticalWorld.State.LIT, "loop dark");
            conserved(w);
        });

        run("lens-focus", () -> {
            OpticalWorld focus = new OpticalWorld();
            Pos source = p(0, 0, 0), lens = p(1, 0, 0), sink = p(2, 0, 0);
            focus.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0), .05));
            focus.place(lens, OpticalPart.lens(NEG_X, 1.0, Spectrum.ONE));
            focus.place(sink, OpticalPart.absorber(1000));
            focus.tick();
            near(reading(focus, lens).incident().total(), 100);
            near(reading(focus, lens).outgoing().total(), 100);
            near(reading(focus, sink).spotRadiusM(), 0);
            conserved(focus);

            OpticalWorld past = new OpticalWorld();
            past.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0), .05));
            past.place(lens, OpticalPart.lens(NEG_X, 1.0, Spectrum.ONE));
            past.place(p(3, 0, 0), OpticalPart.absorber(1000));
            past.tick();
            near(reading(past, p(3, 0, 0)).spotRadiusM(), .05);
            conserved(past);

            OpticalWorld lossy = new OpticalWorld();
            lossy.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0), .05));
            lossy.place(lens, OpticalPart.lens(NEG_X, 1.0, Spectrum.fill(.5)));
            lossy.place(sink, OpticalPart.absorber(1000));
            lossy.tick();
            near(reading(lossy, sink).incident().total(), 50);
            near(reading(lossy, lens).absorbed().total(), 50);
            conserved(lossy);
        });

        run("save-restore", () -> {
            try {
                OpticalWorld w = new OpticalWorld(16, p(-4, -4, -4), p(8, 8, 8));
                Pos source = p(0, 0, 0), mirror = p(2, 0, 0), lens = p(2, 1, 0), sink = p(2, 2, 0), sensor = p(1, 0, 0);
                w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 80, 20, 0), .08));
                w.place(sensor, OpticalPart.sensor(NEG_X, Spectrum.fill(.1), 2));
                w.place(mirror, OpticalPart.mirror(NEG_X, POS_Y, .9));
                w.place(lens, OpticalPart.lens(NEG_Y, 1.5, Spectrum.ONE));
                w.place(sink, OpticalPart.absorber(500));
                ticks(w, 3);
                byte[] snapshot = w.snapshot();
                OpticalWorld restored = OpticalWorld.restore(snapshot);
                for (Pos pos : new Pos[]{source, sensor, mirror, lens, sink}) {
                    check(reading(w, pos).equals(reading(restored, pos)), "restored reading at " + pos);
                }
                check(w.balance().equals(restored.balance()), "restored balance");
                check(w.beams().size() == restored.beams().size(), "restored beams");
                check(restored.maxRange() == 16, "restored range");
                for (int i = 0; i < 4; i++) {
                    w.tick();
                    restored.tick();
                    check(reading(w, sink).equals(reading(restored, sink)), "diverged after restore");
                    check(reading(w, sensor).equals(reading(restored, sensor)), "sample diverged");
                }
                check(reading(restored, sink).storedJ() > 0, "restored heat not advancing");
                boolean rejected = false;
                try {
                    OpticalWorld.restore(java.util.Arrays.copyOf(snapshot, snapshot.length - 1));
                } catch (java.io.IOException expected) {
                    rejected = true;
                }
                check(rejected, "corrupt snapshot accepted");
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        });

        run("network-membership", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), splitter = p(1, 0, 0);
            Pos straight = p(2, 0, 0), turned = p(1, 1, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(splitter, OpticalPart.splitter(NEG_X, POS_Y, .5));
            w.place(straight, OpticalPart.absorber(1000));
            w.place(turned, OpticalPart.absorber(1000));
            w.tick();
            OpticalWorld.Network network = w.networkAt(splitter).orElseThrow();
            check(network.members().size() == 4, "members " + network.members().size());
            check(network.anchor().equals(source), "anchor " + network.anchor());
            check(w.networkAt(turned).orElseThrow().anchor().equals(source), "shared anchor");
            check(network.balance().emitted().total() == 100, "emitted");
            check(network.balance().absorbed().total() == 100, "absorbed");
            check(w.networkAt(p(5, 5, 5)).isEmpty(), "unknown network");
            check(network.links().size() == 4, "structural links " + network.links().size());

            w.setSourceLevel(source, 0);
            w.tick();
            OpticalWorld.Network dark = w.networkAt(turned).orElseThrow();
            check(dark.members().size() == 4, "dark network changed membership");
            check(dark.balance().emitted().total() == 0, "dark emitted");
            check(dark.links().size() == 4, "dark structural links");

            w.remove(straight);
            w.tick();
            check(w.networkAt(source).orElseThrow().members().size() == 3,
                    "split after removal");
            OpticalWorld isolated = new OpticalWorld();
            Pos lone = p(3, 3, 3);
            isolated.place(lone, OpticalPart.absorber(1000));
            isolated.tick();
            OpticalWorld.Network single = isolated.networkAt(lone).orElseThrow();
            check(single.anchor().equals(lone) && single.members().size() == 1, "isolated absorber");
            check(single.balance().emitted().isZero(), "isolated emitted");
        });

        run("view-breakpoints", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), splitter = p(1, 0, 0);
            Pos straight = p(2, 0, 0), turned = p(1, 1, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(splitter, OpticalPart.splitter(NEG_X, POS_Y, .5));
            w.place(straight, OpticalPart.absorber(1000));
            w.place(turned, OpticalPart.absorber(1000));
            w.tick();
            check(!w.setBreakpoint(splitter, Facing.POS_Z, true), "invalid face accepted");
            check(w.setBreakpoint(splitter, POS_X, true), "breakpoint refused");
            check(w.isBreakpoint(splitter, POS_X), "breakpoint not stored");
            OpticalWorld.Segment left = w.segmentAt(splitter).orElseThrow();
            check(left.members().size() == 3, "segment left members " + left.members().size());
            check(left.balance().conserved(1e-9), "left not conserved " + left.balance());
            near(left.balance().emitted().total(), 100);
            near(left.balance().absorbed().total(), 50);
            near(left.balance().outflow().total(), 50);
            near(left.balance().inflow().total(), 0);
            check(left.boundaries().size() == 1 && left.boundaries().get(0).outgoing(), "left boundary");
            OpticalWorld.Segment right = w.segmentAt(straight).orElseThrow();
            check(right.members().size() == 1, "segment right members");
            check(right.balance().conserved(1e-9), "right not conserved " + right.balance());
            near(right.balance().inflow().total(), 50);
            near(right.balance().absorbed().total(), 50);
            check(right.anchor().equals(straight), "right anchor");

            check(w.setBreakpoint(splitter, POS_X, false), "remove breakpoint");
            check(w.segmentAt(splitter).orElseThrow().members().size() == 4, "rejoin");
            check(w.setBreakpoint(source, POS_X, true), "source breakpoint");
            OpticalWorld.Segment sourceOnly = w.segmentAt(source).orElseThrow();
            check(sourceOnly.members().size() == 1, "source segment");
            check(sourceOnly.balance().conserved(1e-9), "source conserved " + sourceOnly.balance());
            near(sourceOnly.balance().outflow().total(), 100);
            OpticalWorld.Segment downstream = w.segmentAt(splitter).orElseThrow();
            check(downstream.members().size() == 3, "downstream segment");
            check(downstream.balance().conserved(1e-9), "downstream conserved " + downstream.balance());
            near(downstream.balance().inflow().total(), 100);
            try {
                OpticalWorld restored = OpticalWorld.restore(w.snapshot());
                check(restored.isBreakpoint(source, POS_X), "restored breakpoint missing");
                check(restored.segmentAt(source).orElseThrow().members().size() == 1,
                        "restored segmentation");
                check(restored.segmentAt(splitter).orElseThrow().members().size() == 3,
                        "restored downstream");
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        });

        run("connection-breakpoint", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), filter = p(1, 0, 0), lens = p(2, 0, 0), absorber = p(3, 0, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(filter, OpticalPart.filter(NEG_X, Spectrum.ONE));
            w.place(lens, OpticalPart.lens(NEG_X, 1, Spectrum.ONE));
            w.place(absorber, OpticalPart.absorber(1000));
            w.tick();
            check(w.setBreakpoint(filter, POS_X, true), "bidirectional breakpoint refused");
            check(w.isBreakpoint(filter, POS_X), "forward endpoint not marked");
            check(w.isBreakpoint(lens, NEG_X), "reverse endpoint not marked");
            check(w.segmentAt(source).orElseThrow().members().size() == 2,
                    "source segment not split " + w.segmentAt(source).orElseThrow().members().size());
            check(w.segmentAt(absorber).orElseThrow().members().size() == 2,
                    "absorber segment not split " + w.segmentAt(absorber).orElseThrow().members().size());
            check(w.setBreakpoint(lens, NEG_X, false), "reverse removal refused");
            check(w.segmentAt(source).orElseThrow().members().size() == 4,
                    "connection not rejoined through reverse interface");
        });

        run("lazy-energy-interval", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), sink = p(2, 0, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(sink, OpticalPart.absorber(1000));
            w.tick();
            near(reading(w, sink).storedJ(), 5);
            ticks(w, 99);
            check(w.solves() == 1, "solved while static " + w.solves());
            near(reading(w, sink).storedJ(), 500);
            near(w.temperatureC(sink), 20.5);
            check(w.stats().ticks() == 100 && w.stats().lastSolveTick() == 1,
                    "stats " + w.stats());

            // 改功率前先按旧功率结算已过去的刻，再让新功率作用于后续刻。
            check(w.setSourceLevel(source, 0), "level refused");
            w.tick();
            near(reading(w, sink).storedJ(), 500);
            ticks(w, 20);
            near(reading(w, sink).storedJ(), 500);
            check(w.solves() == 2, "source change solve " + w.solves());
            w.setSourceLevel(source, 1);
            w.tick();
            near(reading(w, sink).storedJ(), 505);
            conserved(w);
        });

        run("static-schedule-and-sensors", () -> {
            OpticalWorld w = new OpticalWorld();
            Pos source = p(0, 0, 0), sensorFast = p(1, 0, 0), sensorSlow = p(2, 0, 0);
            Pos sink = p(3, 0, 0), otherSource = p(0, 8, 0), otherSink = p(2, 8, 0);
            w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 100, 0, 0)));
            w.place(sensorFast, OpticalPart.sensor(NEG_X, Spectrum.ZERO, 2));
            w.place(sensorSlow, OpticalPart.sensor(NEG_X, Spectrum.ZERO, 5));
            w.place(sink, OpticalPart.absorber(1000));
            w.place(otherSource, OpticalPart.source(POS_X, Spectrum.of(0, 10, 0, 0)));
            w.place(otherSink, OpticalPart.absorber(1000));
            w.tick();
            check(w.solves() == 1, "initial solves " + w.solves());
            ticks(w, 9);
            check(w.solves() == 1, "static ticks solved again " + w.solves());
            check(reading(w, sensorFast).sample().orElseThrow().tick() == 9,
                    "fast sample " + reading(w, sensorFast).sample());
            check(reading(w, sensorSlow).sample().orElseThrow().tick() == 6,
                    "slow sample " + reading(w, sensorSlow).sample());
            near(reading(w, otherSink).storedJ(), 5);
            w.setSourceLevel(otherSource, 0);
            w.tick();
            check(w.solves() == 2, "source change solve " + w.solves());
            near(reading(w, otherSink).storedJ(), 5);
            near(reading(w, sink).storedJ(), 55);
            conserved(w);
            check(w.stats().energyParts() == 2 && w.stats().sensors() == 2,
                    "stats " + w.stats());
        });

        run("large-static-network", () -> {
            OpticalWorld w = new OpticalWorld();
            int pairs = 120;
            for (int i = 0; i < pairs; i++) {
                Pos source = p(0, i * 2, 0), sink = p(2, i * 2, 0);
                w.place(source, OpticalPart.source(POS_X, Spectrum.of(0, 10, 0, 0)));
                w.place(sink, OpticalPart.absorber(1000));
            }
            w.tick();
            check(w.solves() == 1, "initial solves " + w.solves());
            ticks(w, 99);
            check(w.solves() == 1, "static large network solved again " + w.solves());
            check(w.stats().parts() == pairs * 2 && w.stats().energyParts() == pairs,
                    "stats " + w.stats());
            for (int i = 0; i < pairs; i++) {
                near(reading(w, p(2, i * 2, 0)).storedJ(), 50);
            }
        });

        run("validation", () -> {
            boolean rejected = false;
            try {
                OpticalPart.mirror(POS_X, NEG_X, 1);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "mirror through opposite faces accepted");
            rejected = false;
            try {
                OpticalPart.splitter(POS_X, NEG_X, .5);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "splitter with collinear turn accepted");
            rejected = false;
            try {
                OpticalPart.splitter(NEG_X, POS_Y, .9);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "over-unity splitter accepted");
            rejected = false;
            try {
                OpticalPart.sensor(NEG_X, Spectrum.ONE, 0);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "zero-period sensor accepted");
            rejected = false;
            try {
                OpticalPart.lens(NEG_X, 0, Spectrum.ONE);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "non-positive lens focal accepted");
        });

        System.out.println(passed + " optical cases passed");
    }
}
