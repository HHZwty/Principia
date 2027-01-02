package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

/**
 * 两辊的共同工作区。normal 从 a 指向 b，沿世界坐标正方向。
 * 沿辊轴的有效区间为 [overlapStart, overlapStart + width)，单位为米。
 */
public record Nip(RollAssembly a, RollAssembly b, Axis normal, int overlapStart, int width) {
    /** 取重叠区起点所在的 a 辊方块作为物料通道坐标。 */
    public Pos anchor() {
        return a.start().offset(a.axis(), overlapStart - a.first());
    }

    public double gap() {
        // 半径以 m 表示，统一舍入到纳米，避免两次相减放大薄板尺寸误差。
        return Math.max(0.0, Math.rint((1.0 - (a.radius() + b.radius())) * 1e9) / 1e9);
    }

    public Axis feedAxis() {
        for (Axis axis : Axis.values()) {
            if (axis != a.axis() && axis != normal) return axis;
        }
        throw new IllegalStateException("无法确定进料轴");
    }

    /** 右手定则。沿进料轴的两表面速度分别为 sign * ωa * ra 和 -sign * ωb * rb。 */
    public int feedSign() {
        return switch (a.axis()) {
            case X -> normal == Axis.Y ? 1 : -1;
            case Y -> normal == Axis.Z ? 1 : -1;
            case Z -> normal == Axis.X ? 1 : -1;
        };
    }
}
