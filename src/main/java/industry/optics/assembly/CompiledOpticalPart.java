package industry.optics.assembly;

import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 组装构件编译后的黑盒结果：part 可直接交给现有 OpticalWorld 使用；
 * interfaces/transfers 是把边缘接口和跨引擎转换描述交给适配器读取的编译产物；
 * modulations 是周期函数性质的描述，当前稳态求解使用 part.response（平均响应），
 * 需要时可通过 responseAt(tick) 取得瞬时被动响应。
 */
public record CompiledOpticalPart(OpticalPart part, List<ResponseModulation> modulations,
                                  List<InterfacePort> interfaces, List<InterfaceTransfer> transfers,
                                  OpticalConstruction construction, int compilerVersion) {
    public static final int MAX_INTERFACES = 64;
    public static final int MAX_TRANSFERS = 64;

    public CompiledOpticalPart {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(construction, "construction");
        Objects.requireNonNull(modulations, "modulations");
        Objects.requireNonNull(interfaces, "interfaces");
        Objects.requireNonNull(transfers, "transfers");
        modulations = List.copyOf(modulations);
        interfaces = List.copyOf(interfaces);
        transfers = List.copyOf(transfers);
        if (compilerVersion < 1) throw new IllegalArgumentException("编译版本须为正");
        if (modulations.size() > 64 || interfaces.size() > MAX_INTERFACES || transfers.size() > MAX_TRANSFERS) {
            throw new IllegalArgumentException("编译结果的调制/接口/转换数量超过上限");
        }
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
        Set<String> roles = new HashSet<>();
        Set<String> sockets = new HashSet<>();
        for (InterfacePort port : interfaces) {
            if (!roles.add(port.role())) throw new IllegalArgumentException("编译结果接口 role 重复: " + port.role());
            if (!sockets.add(port.socketId())) {
                throw new IllegalArgumentException("编译结果多个接口占用同一插槽: " + port.socketId());
            }
        }
        if (!interfaces.isEmpty() || !construction.bindings().isEmpty()) {
            if (interfaces.size() != construction.bindings().size()) {
                throw new IllegalArgumentException("构造记录的接口绑定数量与编译接口不一致");
            }
            for (InterfacePort port : interfaces) {
                OpticalConstruction.PortBinding binding = construction.bindings().stream()
                        .filter(candidate -> candidate.role().equals(port.role()))
                        .findFirst().orElse(null);
                if (binding == null || !binding.socketId().equals(port.socketId())) {
                    throw new IllegalArgumentException("构造记录的接口绑定与编译接口不一致: " + port.role());
                }
            }
        }
        Set<String> transferIds = new HashSet<>();
        for (InterfaceTransfer transfer : transfers) {
            if (!transferIds.add(transfer.id())) {
                throw new IllegalArgumentException("编译结果转换 id 重复: " + transfer.id());
            }
            for (String role : transfer.inputRoles()) {
                requirePort(interfaces, role, false, "输入");
            }
            for (String role : transfer.outputRoles()) {
                requirePort(interfaces, role, true, "输出");
            }
            if (transfer.energyRole() != null) {
                requirePort(interfaces, transfer.energyRole(), false, "能量");
            }
        }
    }

    private static void requirePort(List<InterfacePort> interfaces, String role,
                                    boolean output, String label) {
        InterfacePort port = interfaces.stream()
                .filter(candidate -> candidate.role().equals(role))
                .findFirst().orElse(null);
        if (port == null) {
            throw new IllegalArgumentException(label + "转换引用了不存在的接口: " + role);
        }
        if (output && port.direction() == InterfaceDirection.INPUT) {
            throw new IllegalArgumentException("输出转换不能使用输入接口: " + role);
        }
        if (!output && port.direction() == InterfaceDirection.OUTPUT) {
            throw new IllegalArgumentException(label + "转换不能使用输入方向相反的接口: " + role);
        }
    }

    /** 旧版不含边缘接口的构造器；读取 v1 快照或旧代码时使用。 */
    public CompiledOpticalPart(OpticalPart part, List<ResponseModulation> modulations,
                               OpticalConstruction construction, int compilerVersion) {
        this(part, modulations, List.of(), List.of(), construction, compilerVersion);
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
