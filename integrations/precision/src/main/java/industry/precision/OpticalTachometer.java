package industry.precision;

import industry.core.Workshop;
import industry.foundation.Channel;
import industry.foundation.Checkpointable;
import industry.foundation.Pos;
import industry.foundation.SignalFrame;
import industry.optics.OpticalWorld;
import industry.optics.SlottedDisc;
import industry.runtime.SimulationScheduler.Binding;
import industry.runtime.SimulationScheduler.Checkpoint;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.OptionalDouble;
import static industry.foundation.Channel.Quantity.*;

/** Wiring for one disc, one detector and one pulse counter in a coupled region. */
public final class OpticalTachometer {
    private final SlottedDisc disc;
    private final double bearing;
    private final int windowTicks;
    private final Channel angle, light, measured;

    public OpticalTachometer(String id, String mechanics, String optics, SlottedDisc disc,
                             Pos sensor, int windowTicks) {
        this.disc = disc;
        this.bearing = disc.bearing(sensor);
        if (windowTicks < 1) throw new IllegalArgumentException("Empty measurement window");
        this.windowTicks = windowTicks;
        int side = Integer.compare(disc.hub().coordinate(disc.axis()), sensor.coordinate(disc.axis()));
        angle = new Channel(mechanics, id + "/disc", disc.hub(), disc.axis(), 1, ANGLE);
        light = new Channel(optics, id + "/beam", sensor, disc.axis(), side, POWER);
        measured = new Channel(id, "magnitude", sensor, disc.axis(), side, ANGULAR_SPEED);
    }

    /** Bind these samplers to the two independent solvers. Omit a channel on removal/unload. */
    public Map<Channel, Double> motion(Workshop workshop) {
        var part = workshop.partsView().get(disc.hub());
        if (part == null || part.axis() != disc.axis() || part.inertia() <= 0) return Map.of();
        return Map.of(angle, workshop.angle(disc.hub()));
    }

    public Map<Channel, Double> illumination(OpticalWorld world) {
        var power = disc.illumination(world, light.position());
        return power.isPresent() ? Map.of(light, power.getAsDouble()) : Map.of();
    }

    public Channel measured() { return measured; }

    public Binding<Detector> binding() {
        return new Binding<>(measured.owner(), this::restore, Detector::accept, Detector::output);
    }

    public byte[] initial(long tick) throws IOException {
        return new Detector(tick).snapshot();
    }

    // A phase from another shaft must never be joined to this shaft's first sample.
    private static void writeEndpoint(DataOutputStream out, Channel channel) throws IOException {
        out.writeUTF(channel.owner());
        out.writeUTF(channel.port());
        out.writeUTF(channel.axis().name());
        out.writeInt(channel.position().x());
        out.writeInt(channel.position().y());
        out.writeInt(channel.position().z());
    }

    private static boolean matches(DataInputStream in, Channel channel) throws IOException {
        return in.readUTF().equals(channel.owner()) && in.readUTF().equals(channel.port())
                && in.readUTF().equals(channel.axis().name()) && in.readInt() == channel.position().x()
                && in.readInt() == channel.position().y() && in.readInt() == channel.position().z();
    }

    public record Reading(long throughTick, long edges, PulseCounter.Status status, OptionalDouble rpm) {}

    public Reading read(Checkpoint checkpoint) throws IOException {
        Detector detector = restore(checkpoint.state(measured.owner()));
        if (detector.ticks != checkpoint.frame().tick()) throw new IOException("Mismatched boundary");
        return new Reading(detector.ticks - 1, detector.edges, detector.counter.status(), detector.counter.rpm());
    }

    /** A boundary is consumed one scheduler step later. Only adjacent lit samples form a sweep. */
    public final class Detector implements Checkpointable {
        private long ticks;
        private boolean armed;
        private double previous;
        private long edges;
        private PulseCounter counter = new PulseCounter(disc.slots(), windowTicks);
        private SignalFrame input;

        private Detector(long ticks) {
            if (ticks < 0) throw new IllegalArgumentException("Negative clock");
            this.ticks = ticks;
        }

        private void accept(SignalFrame frame) {
            if (frame.tick() != ticks || input != null) throw new IllegalStateException("Invalid sample");
            input = frame;
        }

        @Override public long ticks() { return ticks; }

        @Override public void tick() {
            if (input == null) throw new IllegalStateException("Missing sample");
            var phase = input.read(angle);
            boolean valid = phase.isPresent() && input.read(light).orElse(0) > 0;
            edges = 0;
            if (valid && armed) {
                edges = disc.risingEdges(previous, phase.getAsDouble(), bearing);
                counter = counter.sample(edges);
            } else {
                counter = new PulseCounter(disc.slots(), windowTicks, 0, 0, valid ? -1 : 0);
            }
            armed = valid;
            previous = valid ? phase.getAsDouble() : 0;
            input = null;
            ticks++;
        }

        private Map<Channel, Double> output() {
            var rpm = counter.rpm();
            return rpm.isEmpty() ? Map.of() : Map.of(measured, rpm.getAsDouble() * (2 * Math.PI / 60));
        }

        @Override public byte[] snapshot() throws IOException {
            if (input != null) throw new IllegalStateException("Uncommitted input");
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(0x54414332); // TAC2
                writeEndpoint(out, angle);
                writeEndpoint(out, light);
                out.writeInt(disc.slots());
                out.writeDouble(bearing);
                out.writeInt(windowTicks);
                out.writeLong(ticks);
                out.writeBoolean(armed);
                out.writeDouble(previous);
                out.writeLong(edges);
                out.writeInt(counter.elapsed());
                out.writeLong(counter.pending());
                out.writeLong(counter.lastCount());
            }
            return bytes.toByteArray();
        }
    }

    private Detector restore(byte[] bytes) throws IOException {
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != 0x54414332 || !matches(in, angle) || !matches(in, light)
                    || in.readInt() != disc.slots()
                    || in.readDouble() != bearing || in.readInt() != windowTicks)
                throw new IOException("Incompatible tachometer");
            var d = new Detector(in.readLong());
            d.armed = in.readBoolean();
            d.previous = in.readDouble();
            d.edges = in.readLong();
            d.counter = new PulseCounter(disc.slots(), windowTicks, in.readInt(), in.readLong(), in.readLong());
            if (in.read() != -1 || !Double.isFinite(d.previous) || d.edges < 0)
                throw new IOException("Invalid tachometer state");
            return d;
        } catch (IllegalArgumentException bad) {
            throw new IOException("Invalid tachometer snapshot", bad);
        }
    }
}
