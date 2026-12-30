package industry.core;

/** 仅评估局部接触。能否带载转动、工件何时离开辊隙由外部仿真决定。 */
final class Deformation {
    private Deformation() {}

    /** force 为分离力（N），torqueA/B 为各辊上的阻力矩幅值（N·m）。 */
    record Plan(Workpiece output, double force, double torqueA, double torqueB, boolean bites) {}

    static Plan plan(Workpiece input, double gap, double radiusA, double radiusB,
                     boolean toothedA, boolean toothedB) {
        if (!(gap > 0 && radiusA > 0 && radiusB > 0 && Double.isFinite(gap + radiusA + radiusB))) {
            throw new IllegalArgumentException("辊隙和辊半径必须为有限正数");
        }
        double draft = input.thickness() - gap;
        // 辊隙由浮点坐标相减得到，消除同尺寸物料重复过辊时的舍入误差。
        if (draft <= 1e-12) return new Plan(input, 0, 0, 0, true);

        // 钢板按平面接触。矿粒近似为圆，求粒心轨迹时两辊半径各加上粒半径。
        double a = radiusA + input.particleSize() * 0.5;
        double b = radiusB + input.particleSize() * 0.5;
        Plan rejected = new Plan(input, 0, 0, 0, false);
        if (draft >= 2 * Math.min(a, b)) return rejected;

        // 入口处两圆弓高之和等于压下量，联立两圆方程可得 A 侧弓高和投影接触长度。
        double sagA = draft * (2 * b - draft) / (2 * (a + b - draft));
        double sagB = draft - sagA;
        double contact = Math.sqrt(sagA * (2 * a - sagA));
        if (!grips(contact, a - sagA, toothedA) || !grips(contact, b - sagB, toothedB)) {
            return rejected;
        }

        // 原型采用均布压力，合力作用点取接触区中点。双辊各承担一份反扭矩。
        double force = input.strength() * input.width() * contact;
        double torque = force * contact * 0.5;
        return new Plan(input.reducedTo(gap), force, torque, torque, true);
    }

    private static boolean grips(double contact, double normal, boolean toothed) {
        // 两侧分别满足 tan(咬入角) ≤ 等效摩擦系数。齿对物料的抓取折算进系数。
        return normal > 0 && contact <= normal * (toothed ? 0.65 : 0.22);
    }
}
