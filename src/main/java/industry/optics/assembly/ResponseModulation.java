package industry.optics.assembly;

import industry.optics.Spectrum;
import java.util.Objects;

/**
 * 周期性的逐频段响应调制：response(t) = baseline + amplitude * cos(2π(t + phase) / period)。
 * baseline 是编译后构件的平均响应；各频段瞬时响应必须保持在 [0, 1]，因此这种调制是被动且守恒的。
 */
public record ResponseModulation(Spectrum amplitude, int periodTicks, int phaseTicks) {
    public ResponseModulation {
        Objects.requireNonNull(amplitude, "amplitude");
        if (!amplitude.allAtMost(1)) throw new IllegalArgumentException("响应调制幅度不能超过 1");
        if (periodTicks < 2) throw new IllegalArgumentException("响应调制周期至少为 2 刻");
    }

    public double cosine(long tick) {
        long offset = Math.floorMod(tick + (long) phaseTicks, (long) periodTicks);
        return Math.cos(2.0 * Math.PI * offset / periodTicks);
    }
}
