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
        });

        System.out.println(passed + " optical cases passed");
    }
}
