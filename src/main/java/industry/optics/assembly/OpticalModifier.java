package industry.optics.assembly;

import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 可安装到粗胚槽位上的小原件：占地 footprint、编译效果，以及边缘接口需求和提供。 */
public record OpticalModifier(String id, int width, int height,
                              Set<OpticalPart.Kind> allowedKinds, List<Effect> effects,
                              List<InterfaceRequirement> requires,
                              List<InterfaceProvision> provides,
                              List<InterfaceTransfer> transfers) {
    public static final int MAX_INTERFACE_DECLARATIONS = 64;

    public OpticalModifier {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("小原件需要非空 id");
        if (width < 1 || height < 1 || width > OpticalBlank.MAX_GRID || height > OpticalBlank.MAX_GRID) {
            throw new IllegalArgumentException("小原件 footprint 须在 1.." + OpticalBlank.MAX_GRID + " 之间");
        }
        Objects.requireNonNull(allowedKinds, "allowedKinds");
        allowedKinds = Set.copyOf(allowedKinds);
        if (allowedKinds.isEmpty()) throw new IllegalArgumentException("小原件至少要声明一个允许的粗胚种类");
        Objects.requireNonNull(effects, "effects");
        effects = List.copyOf(effects);
        Objects.requireNonNull(requires, "requires");
        requires = List.copyOf(requires);
        Objects.requireNonNull(provides, "provides");
        provides = List.copyOf(provides);
        Objects.requireNonNull(transfers, "transfers");
        transfers = List.copyOf(transfers);
        if (requires.size() > MAX_INTERFACE_DECLARATIONS || provides.size() > MAX_INTERFACE_DECLARATIONS
                || transfers.size() > MAX_INTERFACE_DECLARATIONS) {
            throw new IllegalArgumentException("小原件接口需求/提供/转换数量超过上限 " + MAX_INTERFACE_DECLARATIONS);
        }
        if (effects.isEmpty() && requires.isEmpty() && provides.isEmpty() && transfers.isEmpty()) {
            throw new IllegalArgumentException("小原件至少需要一个效果或接口声明");
        }
        java.util.Set<String> requiredRoles = new java.util.HashSet<>();
        for (InterfaceRequirement requirement : requires) {
            if (!requiredRoles.add(requirement.role())) {
                throw new IllegalArgumentException("小原件接口需求 role 重复: " + requirement.role());
            }
        }
        java.util.Set<String> providedRoles = new java.util.HashSet<>();
        for (InterfaceProvision provision : provides) {
            if (!providedRoles.add(provision.role())) {
                throw new IllegalArgumentException("小原件接口提供 role 重复: " + provision.role());
            }
        }
    }

    /** 不声明边缘接口的旧式小原件。 */
    public OpticalModifier(String id, int width, int height,
                           Set<OpticalPart.Kind> allowedKinds, List<Effect> effects) {
        this(id, width, height, allowedKinds, effects, List.of(), List.of(), List.of());
    }

    /** 编译到最终构件时执行的效果；效果在装配时一次性求值，运行时不再检查内部构造。 */
    public sealed interface Effect permits ScaleResponse, SetResponse, ScaleCoefficient, SetCoefficient,
            AddHeatCapacity, SetHeatCapacity, SetSamplePeriod, SetCapability, SetBeamRadius,
            SetEmission, ScaleEmission, AddResponseModulation {}

    /** 逐频段乘以透射/耦合系数。 */
    public record ScaleResponse(Spectrum factor) implements Effect {
        public ScaleResponse {
            Objects.requireNonNull(factor, "factor");
        }
    }

    /** 直接设置逐频段响应（仍会在最终 OpticalPart 校验中检查 <= 1）。 */
    public record SetResponse(Spectrum response) implements Effect {
        public SetResponse {
            Objects.requireNonNull(response, "response");
        }
    }

    /** 按比例调整系数：透镜焦距、镜子反射率、分光比等。 */
    public record ScaleCoefficient(double factor) implements Effect {
        public ScaleCoefficient {
            if (!Double.isFinite(factor) || factor < 0) throw new IllegalArgumentException("系数倍率无效");
        }
    }

    public record SetCoefficient(double value) implements Effect {
        public SetCoefficient {
            if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("系数值无效");
        }
    }

    public record AddHeatCapacity(double joulesPerKelvin) implements Effect {
        public AddHeatCapacity {
            if (!Double.isFinite(joulesPerKelvin) || joulesPerKelvin <= 0) {
                throw new IllegalArgumentException("热容增量须为正");
            }
        }
    }

    public record SetHeatCapacity(double joulesPerKelvin) implements Effect {
        public SetHeatCapacity {
            if (!Double.isFinite(joulesPerKelvin) || joulesPerKelvin <= 0) {
                throw new IllegalArgumentException("热容须为正");
            }
        }
    }

    public record SetSamplePeriod(int ticks) implements Effect {
        public SetSamplePeriod {
            if (ticks < 1) throw new IllegalArgumentException("采样周期须为正");
        }
    }

    public record SetCapability(OpticalCapability capability) implements Effect {
        public SetCapability {
            Objects.requireNonNull(capability, "capability");
        }
    }

    public record SetBeamRadius(double radiusMeters) implements Effect {
        public SetBeamRadius {
            if (!Double.isFinite(radiusMeters) || radiusMeters < 0) {
                throw new IllegalArgumentException("光束半宽须为非负有限数");
            }
        }
    }

    public record SetEmission(Spectrum emission) implements Effect {
        public SetEmission {
            Objects.requireNonNull(emission, "emission");
        }
    }

    public record ScaleEmission(Spectrum factor) implements Effect {
        public ScaleEmission {
            Objects.requireNonNull(factor, "factor");
        }
    }

    /** 附加值在编译时展开为周期性调制描述；平均响应保持在最终 part.response 中。 */
    public record AddResponseModulation(ResponseModulation modulation) implements Effect {
        public AddResponseModulation {
            Objects.requireNonNull(modulation, "modulation");
        }
    }
}
