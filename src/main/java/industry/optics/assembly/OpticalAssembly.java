package industry.optics.assembly;

import industry.optics.Facing;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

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

    private record Resolution(List<InterfacePort> interfaces, List<InterfaceTransfer> transfers,
                              List<OpticalConstruction.PortBinding> bindings) {}

    /** 解析固定接口与小原件在空闲边缘插槽上提供的接口；插槽不占内部格子。 */
    private Resolution resolveInterfaces() {
        List<InterfacePort> ports = new ArrayList<>();
        List<OpticalConstruction.PortBinding> bindings = new ArrayList<>();
        Set<String> roles = new HashSet<>();
        Set<String> occupied = new HashSet<>();
        for (InterfacePort port : blank.basePorts()) {
            if (!roles.add(port.role())) {
                throw new IllegalArgumentException("粗胚固定接口 role 重复: " + port.role());
            }
            if (!occupied.add(port.socketId())) {
                throw new IllegalArgumentException("粗胚多个固定接口占用同一插槽: " + port.socketId());
            }
            ports.add(port);
            bindings.add(new OpticalConstruction.PortBinding(port.role(), port.socketId(), "blank"));
        }
        List<InterfaceTransfer> transfers = new ArrayList<>();
        for (Placement placement : placements) {
            OpticalModifier modifier = placement.modifier();
            for (InterfaceProvision provision : modifier.provides()) {
                if (!roles.add(provision.role())) {
                    throw new IllegalArgumentException("接口 role 重复: " + provision.role());
                }
                EdgeSocket chosen = null;
                for (EdgeSocket socket : blank.edgeSockets()) {
                    if (occupied.contains(socket.id())) continue;
                    if (provision.preferredSide() != null && socket.side() != provision.preferredSide()) continue;
                    if (!socket.accepts(provision.domain(), provision.grade())) continue;
                    chosen = socket;
                    break;
                }
                if (chosen == null) {
                    throw new IllegalArgumentException("小原件 " + modifier.id() + " 的接口 "
                            + provision.role() + " 找不到可用边缘插槽");
                }
                occupied.add(chosen.id());
                ports.add(new InterfacePort(provision.role(), provision.domain(), provision.direction(),
                        provision.grade(), chosen.id(), chosen.side(), chosen.offset()));
                bindings.add(new OpticalConstruction.PortBinding(provision.role(), chosen.id(), modifier.id()));
            }
            for (InterfaceTransfer transfer : modifier.transfers()) {
                for (InterfaceTransfer existing : transfers) {
                    if (existing.id().equals(transfer.id())) {
                        throw new IllegalArgumentException("转换 id 重复: " + transfer.id());
                    }
                }
                transfers.add(transfer);
            }
        }
        for (Placement placement : placements) {
            for (InterfaceRequirement requirement : placement.modifier().requires()) {
                InterfacePort match = ports.stream()
                        .filter(port -> port.role().equals(requirement.role()))
                        .findFirst().orElse(null);
                if (match == null) {
                    throw new IllegalArgumentException("小原件 " + placement.modifier().id()
                            + " 需要接口 " + requirement.role() + "，但没有可用提供");
                }
                if (!requirement.matches(match)) {
                    throw new IllegalArgumentException("小原件 " + placement.modifier().id()
                            + " 的接口需求 " + requirement.role() + " 与现有接口不匹配");
                }
            }
        }
        return new Resolution(List.copyOf(ports), List.copyOf(transfers), List.copyOf(bindings));
    }

    public OpticalConstruction construction() {
        return construction(resolveInterfaces().bindings());
    }

    private OpticalConstruction construction(List<OpticalConstruction.PortBinding> bindings) {
        List<OpticalConstruction.PlacedModule> modules = new ArrayList<>();
        for (Placement placement : placements) {
            modules.add(new OpticalConstruction.PlacedModule(
                    placement.modifier().id(), placement.x(), placement.y()));
        }
        return new OpticalConstruction(blank.id(), List.copyOf(modules),
                blank.gridWidth(), blank.gridHeight(), bindings);
    }

    /** 按指定朝向编译为可放入光路求解器的黑盒构件。 */
    public CompiledOpticalPart compile(Facing face, Facing turn) {
        Resolution resolution = resolveInterfaces();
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
        return new CompiledOpticalPart(part, List.copyOf(modulations), resolution.interfaces(),
                resolution.transfers(), construction(resolution.bindings()), OpticalAssemblies.COMPILER_VERSION);
    }
}
