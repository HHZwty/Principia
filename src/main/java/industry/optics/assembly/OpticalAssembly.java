package industry.optics.assembly;

import industry.optics.Facing;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 粗胚 + 槽位网格上的小原件组合。结果在编译后成为黑盒构件；
 * 装配合法性（越界、重叠、种类不匹配）在构造时检查，性质合法性在 compile 时检查。
 */
public record OpticalAssembly(OpticalBlank blank, List<Placement> placements) {
    public record Placement(OpticalModifier modifier, int x, int y) {
        public Placement {
            Objects.requireNonNull(modifier, "modifier");
            if (x < 0 || y < 0) throw new IllegalArgumentException("槽位坐标不可为负");
        }
    }

    public OpticalAssembly {
        Objects.requireNonNull(blank, "blank");
        Objects.requireNonNull(placements, "placements");
        List<Placement> sorted = new ArrayList<>(placements);
        sorted.sort(Comparator.comparingInt(Placement::y)
                .thenComparingInt(Placement::x)
                .thenComparing(placement -> placement.modifier().id()));
        boolean[][] occupied = new boolean[blank.gridWidth()][blank.gridHeight()];
        for (Placement placement : sorted) {
            OpticalModifier modifier = placement.modifier();
            if (!modifier.allowedKinds().contains(blank.kind())) {
                throw new IllegalArgumentException("小原件 " + modifier.id() + " 不能安装到 " + blank.id());
            }
            int right = placement.x() + modifier.width();
            int bottom = placement.y() + modifier.height();
            if (placement.x() < 0 || placement.y() < 0
                    || right > blank.gridWidth() || bottom > blank.gridHeight()) {
                throw new IllegalArgumentException("小原件 " + modifier.id() + " 超出槽位网格");
            }
            for (int x = placement.x(); x < right; x++) {
                for (int y = placement.y(); y < bottom; y++) {
                    if (occupied[x][y]) {
                        throw new IllegalArgumentException("小原件 " + modifier.id() + " 与其他原件重叠");
                    }
                    occupied[x][y] = true;
                }
            }
        }
        placements = List.copyOf(sorted);
    }

    public OpticalConstruction construction() {
        List<OpticalConstruction.PlacedModule> modules = new ArrayList<>();
        for (Placement placement : placements) {
            modules.add(new OpticalConstruction.PlacedModule(
                    placement.modifier().id(), placement.x(), placement.y()));
        }
        return new OpticalConstruction(blank.id(), List.copyOf(modules),
                blank.gridWidth(), blank.gridHeight());
    }

    /** 按指定朝向编译为可放入光路求解器的黑盒构件。 */
    public CompiledOpticalPart compile(Facing face, Facing turn) {
        OpticalPart base = blank.basePart(face, turn);
        double coefficient = base.coefficient();
        Spectrum response = base.response();
        Spectrum emission = base.emission();
        double heatCapacity = base.heatCapacityJPerK();
        int samplePeriod = base.samplePeriodTicks();
        OpticalCapability capability = base.capability();
        double beamRadius = base.beamRadiusM();
        List<ResponseModulation> modulations = new ArrayList<>();
        for (Placement placement : placements) {
            for (OpticalModifier.Effect effect : placement.modifier().effects()) {
                if (effect instanceof OpticalModifier.ScaleResponse value) {
                    response = response.hadamard(value.factor());
                } else if (effect instanceof OpticalModifier.SetResponse value) {
                    response = value.response();
                } else if (effect instanceof OpticalModifier.ScaleCoefficient value) {
                    coefficient *= value.factor();
                } else if (effect instanceof OpticalModifier.SetCoefficient value) {
                    coefficient = value.value();
                } else if (effect instanceof OpticalModifier.AddHeatCapacity value) {
                    heatCapacity += value.joulesPerKelvin();
                } else if (effect instanceof OpticalModifier.SetHeatCapacity value) {
                    heatCapacity = value.joulesPerKelvin();
                } else if (effect instanceof OpticalModifier.SetSamplePeriod value) {
                    samplePeriod = value.ticks();
                } else if (effect instanceof OpticalModifier.SetCapability value) {
                    capability = value.capability();
                } else if (effect instanceof OpticalModifier.SetBeamRadius value) {
                    beamRadius = value.radiusMeters();
                } else if (effect instanceof OpticalModifier.SetEmission value) {
                    emission = value.emission();
                } else if (effect instanceof OpticalModifier.ScaleEmission value) {
                    emission = emission.hadamard(value.factor());
                } else if (effect instanceof OpticalModifier.AddResponseModulation value) {
                    modulations.add(value.modulation());
                } else {
                    throw new IllegalStateException("未知小原件效果 " + effect);
                }
            }
        }
        if (!modulations.isEmpty()) {
            if (base.kind() != OpticalPart.Kind.FILTER && base.kind() != OpticalPart.Kind.LENS
                    && base.kind() != OpticalPart.Kind.SENSOR) {
                throw new IllegalArgumentException("只有滤光片、透镜和传感器支持响应调制");
            }
            Spectrum amplitude = Spectrum.ZERO;
            for (ResponseModulation modulation : modulations) {
                amplitude = amplitude.plus(modulation.amplitude());
            }
            for (int band = 0; band < Spectrum.BANDS; band++) {
                if (response.band(band) - amplitude.band(band) < -1e-9
                        || response.band(band) + amplitude.band(band) > 1.0 + 1e-9) {
                    throw new IllegalArgumentException("调制后的逐频段响应超出 [0,1]");
                }
            }
        }
        OpticalPart part = new OpticalPart(base.kind(), face, turn, coefficient, response, emission,
                heatCapacity, samplePeriod, capability, beamRadius);
        return new CompiledOpticalPart(part, List.copyOf(modulations), construction(),
                OpticalAssemblies.COMPILER_VERSION);
    }
}
