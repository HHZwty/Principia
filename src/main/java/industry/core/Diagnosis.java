package industry.core;

import java.util.List;
import java.util.Optional;

/**
 * 观察工具的结构化读数。第一根轴应与 expectedFirstSign 同向，第二根轴反向。
 * 缺支撑坐标指向需要检查的轴承位置。gapM 对皮带为 0。
 */
public record Diagnosis(Workshop.Reading reading, double gapM, int expectedFirstSign,
                        List<Shaft> shafts, List<Pos> missingSupports,
                        Optional<Lane> blockedOutlet, String action) {
    public Diagnosis {
        shafts = List.copyOf(shafts);
        missingSupports = List.copyOf(missingSupports);
    }

    /** 单位 rad/s、N·m。两轴可能属于同一网络，各轴读数不能相加。 */
    public record Shaft(Pos position, double speed, boolean locked,
                        double signedStartingTorque, double requiredTorque) {
        public double deficit(int desiredSign) {
            if (Math.abs(desiredSign)!=1) throw new IllegalArgumentException("Expected +1/-1");
            return Math.max(0,requiredTorque - desiredSign*signedStartingTorque);
        }
    }
}
