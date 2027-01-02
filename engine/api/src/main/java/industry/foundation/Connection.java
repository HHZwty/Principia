package industry.foundation;

import java.util.Objects;
import java.util.Optional;
import static industry.foundation.Port.*;

/**
 * 从第一格向第二格尝试连接。仅接受共享面的邻格。
 * 成功后旋转端口给出 ω₂/ω₁，物料端口给出允许通过的最大宽度，信号端口给出采样周期。
 */
public sealed interface Connection {
    record Drive(double ratio) implements Connection {
        private static final Optional<Connection> DIRECT = Optional.of(new Drive(1));
        private static final Optional<Connection> REVERSED = Optional.of(new Drive(-1));

        private static Optional<Connection> compile(double ratio) {
            if (ratio == 1) return DIRECT;
            if (ratio == -1) return REVERSED;
            if (ratio == 0 || !Double.isFinite(ratio)) return Optional.empty();
            return Optional.of(new Drive(ratio));
        }
    }
    record Passage(double widthM) implements Connection {}
    record Sampling(Quantity quantity, int periodTicks) implements Connection {}

    static Optional<Connection> between(Pos a, IndustrialModule source, Pos b, IndustrialModule sink,
                                        Domain domain) {
        Objects.requireNonNull(domain);
        long dx = (long)b.x() - a.x(), dy = (long)b.y() - a.y(), dz = (long)b.z() - a.z();
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) return Optional.empty();
        Axis normal = dx != 0 ? Axis.X : dy != 0 ? Axis.Y : Axis.Z;
        int side = (int)(dx + dy + dz);
        Port out = source.port(normal, side, domain);
        if (out == null || out.domain() != domain || out.direction() == Direction.IN) return Optional.empty();
        Port in = sink.port(normal, -side, domain);
        if (in == null || in.domain() != domain || in.direction() == Direction.OUT) return Optional.empty();
        if (out instanceof Rotation x && in instanceof Rotation y) {
            if (x.axis() != y.axis() || x.geometry() != y.geometry()) return Optional.empty();
            double ratio = switch (x.geometry()) {
                case AXLE -> x.axis() == normal ? x.factor()/y.factor() : 0;
                case PITCH_CONTACT -> x.axis() != normal && x.size()+y.size() == 80
                        ? -x.size()/y.size() : 0;
                case FINE_PITCH -> x.axis() != normal && x.size()+y.size() == 90
                        ? -x.size()/y.size() : 0;
                case BELT_SURFACE, DRIVE_BELT -> normal != Axis.Y && normal != x.axis() ? x.size()/y.size() : 0;
                default -> 0;
            };
            return Drive.compile(ratio);
        }
        if (out instanceof Material x && in instanceof Material y)
            return Optional.of(new Passage(Math.min(x.widthM(), y.widthM())));
        if (out instanceof Signal x && in instanceof Signal y && x.quantity() == y.quantity())
            return Optional.of(new Sampling(y.quantity(), y.periodTicks()));
        return Optional.empty();
    }
}
