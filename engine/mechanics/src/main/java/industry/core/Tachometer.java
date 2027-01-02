package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;
import industry.foundation.Port;
import industry.foundation.IndustrialModule;
import industry.foundation.Connection;

import java.util.Objects;
import java.util.Optional;

/**
 * 虚拟转速表，从相邻轴端读数，不占用物理格点。连接在下一次结构提交时更新。
 * 第一次在绑定后的首个 tick 采样，之后按周期保持读数，失联时清空。
 */
public final class Tachometer implements IndustrialModule {
    public record Sample(long tick, double radiansPerSecond) {}

    private final Pos source, receiver;
    private final Port.Signal input;
    private final Axis normal;
    private final int facing;
    private Connection.Sampling binding;
    private Sample latest;
    private double factor=1;

    Tachometer(Pos source, Pos receiver, int periodTicks) {
        this.source = Objects.requireNonNull(source);
        this.receiver = Objects.requireNonNull(receiver);
        input = new Port.Signal(Port.Quantity.ANGULAR_SPEED, Port.Direction.IN, periodTicks);
        long dx = (long)source.x()-receiver.x(), dy = (long)source.y()-receiver.y();
        long dz = (long)source.z()-receiver.z();
        if (Math.abs(dx)+Math.abs(dy)+Math.abs(dz) != 1)
            throw new IllegalArgumentException("probe must be adjacent");
        normal = dx != 0 ? Axis.X : dy != 0 ? Axis.Y : Axis.Z;
        facing = (int)(dx+dy+dz);
    }

    @Override
    public Port port(Axis axis, int side, Port.Domain domain) {
        return domain == Port.Domain.SIGNAL && axis == normal && side == facing ? input : null;
    }

    void bind(Part part, boolean changed) {
        Connection link = part == null ? null :
                Connection.between(source, part, receiver, this, Port.Domain.SIGNAL).orElse(null);
        Connection.Sampling next = link instanceof Connection.Sampling s ? s : null;
        if (changed || !Objects.equals(binding, next)) latest = null;
        // Facing points from receiver to source; the source port is on the opposite face.
        Cvt cvt=part==null ? null : part.cvt();
        factor=cvt!=null && (facing<0)==cvt.positiveOutput() ? cvt.ratio() : 1;
        binding = next;
    }

    Pos source() { return source; }
    Pos receiver() { return receiver; }
    int period() { return input.periodTicks(); }
    void restore(Sample sample, long tick) {
        if (!connected() || sample.tick() <= 0 || sample.tick() > tick
                || tick - sample.tick() >= period() || !Double.isFinite(sample.radiansPerSecond()))
            throw new IllegalArgumentException("Invalid probe sample");
        latest = sample;
    }

    void update(long tick, DriveNetwork drive) {
        if (binding != null && (latest == null || tick - latest.tick() >= binding.periodTicks()))
            latest = new Sample(tick, drive.speed(source)*factor);
    }

    public boolean connected() { return binding != null; }
    public Optional<Sample> latest() { return Optional.ofNullable(latest); }
}
