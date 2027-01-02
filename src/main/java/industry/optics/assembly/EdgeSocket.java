package industry.optics.assembly;

import java.util.Objects;
import java.util.Set;

/**
 * 粗胚边缘上一个有限的接口插槽。它不占内部格子，但只能安装一个接口。
 */
public record EdgeSocket(String id, EdgeSide side, int offset, Set<InterfaceDomain> accepts, int grade) {
    public EdgeSocket {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("边缘插槽需要非空 id");
        Objects.requireNonNull(side, "side");
        if (offset < 0) throw new IllegalArgumentException("边缘插槽偏移不能为负");
        Objects.requireNonNull(accepts, "accepts");
        accepts = Set.copyOf(accepts);
        if (accepts.isEmpty()) throw new IllegalArgumentException("边缘插槽至少需要接受一个接口域");
        if (grade < 1) throw new IllegalArgumentException("边缘插槽等级须为正");
    }

    public boolean accepts(InterfaceDomain domain, int requiredGrade) {
        return accepts.contains(domain) && grade >= requiredGrade;
    }
}
