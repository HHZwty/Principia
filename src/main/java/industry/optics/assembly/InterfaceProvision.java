package industry.optics.assembly;

import java.util.Objects;

/** 小原件在空闲边缘插槽上新增一个接口；preferredSide 为 null 时由编译器按插槽顺序选择。 */
public record InterfaceProvision(String role, InterfaceDomain domain, InterfaceDirection direction,
                                 int grade, EdgeSide preferredSide) {
    public InterfaceProvision {
        if (role == null || role.isBlank()) throw new IllegalArgumentException("接口提供需要非空 role");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(direction, "direction");
        if (grade < 1) throw new IllegalArgumentException("接口提供等级须为正");
    }
}
