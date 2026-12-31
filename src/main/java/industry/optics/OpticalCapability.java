package industry.optics;

/**
 * 工艺头自身声明的用光能力。引擎只负责把光束功率和累积能量送进读取端，
 * 是否达到功率门槛、是否攒够剂量由这里的数据判定，与“切割/雕刻”等外部功能无关。
 */
public record OpticalCapability(String name, double requiredPowerW, double requiredDoseJ) {
    public OpticalCapability {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("能力名称不能为空");
        if (!(requiredPowerW > 0) || !Double.isFinite(requiredPowerW)
                || !(requiredDoseJ > 0) || !Double.isFinite(requiredDoseJ)) {
            throw new IllegalArgumentException("能力阈值必须为有限正数");
        }
    }
}
