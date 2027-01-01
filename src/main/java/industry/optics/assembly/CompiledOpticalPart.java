package industry.optics.assembly;

import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.List;
import java.util.Objects;

/**
 * 组装构件编译后的黑盒结果：part 可直接交给现有 OpticalWorld 使用；
 * modulations 是周期函数性质的描述，当前稳态求解使用 part.response（平均响应），
 * 需要时可通过 responseAt(tick) 取得瞬时被动响应。
 */
public record CompiledOpticalPart(OpticalPart part, List<ResponseModulation> modulations,
                                  OpticalConstruction construction, int compilerVersion) {
    public CompiledOpticalPart {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(construction, "construction");
        Objects.requireNonNull(modulations, "modulations");
        modulations = List.copyOf(modulations);
        if (compilerVersion < 1) throw new IllegalArgumentException("编译版本须为正");
        if (!modulations.isEmpty()) {
            if (part.kind() != OpticalPart.Kind.FILTER
                    && part.kind() != OpticalPart.Kind.LENS && part.kind() != OpticalPart.Kind.SENSOR) {
                throw new IllegalArgumentException("只有滤光片、透镜和传感器支持逐频段响应调制");
            }
            Spectrum amplitude = Spectrum.ZERO;
            for (ResponseModulation modulation : modulations) {
                amplitude = amplitude.plus(modulation.amplitude());
            }
            for (int band = 0; band < Spectrum.BANDS; band++) {
                if (part.response().band(band) - amplitude.band(band) < -1e-9
                        || part.response().band(band) + amplitude.band(band) > 1.0 + 1e-9) {
                    throw new IllegalArgumentException("调制后的逐频段响应超出 [0,1]");
                }
            }
        }
    }

    public boolean dynamic() {
        return !modulations.isEmpty();
    }

    /** 编译结果的平均响应；当前 OpticalWorld 稳态求解直接用 part。 */
    public Spectrum responseAt(long tick) {
        if (modulations.isEmpty()) return part.response();
        double[] values = {part.response().uv(), part.response().visible(),
                part.response().nearIr(), part.response().midIr()};
        for (ResponseModulation modulation : modulations) {
            double cosine = modulation.cosine(tick);
            for (int band = 0; band < Spectrum.BANDS; band++) {
                values[band] += modulation.amplitude().band(band) * cosine;
            }
        }
        for (int band = 0; band < values.length; band++) {
            values[band] = Math.max(0.0, Math.min(1.0, values[band]));
        }
        return new Spectrum(values[0], values[1], values[2], values[3]);
    }
}
