package industry.optics.assembly;

import java.util.Objects;

/** 编译后最终暴露在一个边缘插槽上的接口。 */
public record InterfacePort(String role, InterfaceDomain domain, InterfaceDirection direction,
                            int grade, String socketId, EdgeSide side, int offset) {
    public InterfacePort {
        if (role == null || role.isBlank()) throw new IllegalArgumentException("接口需要非空 role");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(direction, "direction");
        if (grade < 1) throw new IllegalArgumentException("接口等级须为正");
        if (socketId == null || socketId.isBlank()) throw new IllegalArgumentException("接口需要插槽 id");
        Objects.requireNonNull(side, "side");
        if (offset < 0) throw new IllegalArgumentException("接口插槽偏移不能为负");
    }
}
