package industry.optics.assembly;

import java.util.Objects;

/** 小原件需要已存在的接口（优先匹配粗胚固定接口，也可匹配其他小原件提供的接口）。 */
public record InterfaceRequirement(String role, InterfaceDomain domain,
                                   InterfaceDirection direction, int minGrade) {
    public InterfaceRequirement {
        if (role == null || role.isBlank()) throw new IllegalArgumentException("接口需求需要非空 role");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(direction, "direction");
        if (minGrade < 1) throw new IllegalArgumentException("接口需求等级须为正");
    }

    public boolean matches(InterfacePort port) {
        if (!role.equals(port.role()) || domain != port.domain() || port.grade() < minGrade) return false;
        return direction == port.direction() || port.direction() == InterfaceDirection.BIDIRECTIONAL;
    }
}
