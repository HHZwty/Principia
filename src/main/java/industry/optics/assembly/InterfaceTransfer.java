package industry.optics.assembly;

import java.util.List;
import java.util.Objects;

/**
 * 跨接口/跨引擎转换的描述符：例如 optical_to_electrical 消耗光输入和 power 输入，
 * 输出电信号，效率 0.7，其余作为损耗/热。当前只编译与保存，运行期转换由对应引擎实现。
 */
public record InterfaceTransfer(String id, String kind, List<String> inputRoles,
                                List<String> outputRoles, String energyRole,
                                double efficiency, String function) {
    public InterfaceTransfer {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("转换需要非空 id");
        if (kind == null || kind.isBlank()) throw new IllegalArgumentException("转换需要非空 kind");
        Objects.requireNonNull(inputRoles, "inputRoles");
        Objects.requireNonNull(outputRoles, "outputRoles");
        inputRoles = List.copyOf(inputRoles);
        outputRoles = List.copyOf(outputRoles);
        if (inputRoles.isEmpty() || outputRoles.isEmpty()) {
            throw new IllegalArgumentException("转换至少需要一个输入和一个输出接口");
        }
        for (String role : inputRoles) {
            if (role == null || role.isBlank()) throw new IllegalArgumentException("转换输入 role 不可为空");
        }
        for (String role : outputRoles) {
            if (role == null || role.isBlank()) throw new IllegalArgumentException("转换输出 role 不可为空");
        }
        if (energyRole != null && energyRole.isBlank()) throw new IllegalArgumentException("能量 role 不可为空白");
        if (!Double.isFinite(efficiency) || efficiency <= 0 || efficiency > 1) {
            throw new IllegalArgumentException("转换效率必须在 (0,1] 内");
        }
        if (function == null || function.isBlank()) {
            throw new IllegalArgumentException("转换需要非空 function 描述");
        }
    }
}
