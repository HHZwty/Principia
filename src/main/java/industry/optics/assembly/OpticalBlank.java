package industry.optics.assembly;

import industry.optics.Facing;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.Objects;

/**
 * 机械加工得到的粗胚：只声明构件种类、端口方向和可安装小原件的槽位网格。
 * 基值代表未加装小原件时的粗糙状态；编译时由小原件修改为最终性质。
 */
public record OpticalBlank(String id, OpticalPart.Kind kind, int gridWidth, int gridHeight,
                           double baseCoefficient, Spectrum baseResponse, Spectrum baseEmission,
                           double baseHeatCapacity, int baseSamplePeriod,
                           OpticalCapability baseCapability, double baseBeamRadius) {
    public static final int MAX_GRID = 16;

    public OpticalBlank {
        Objects.requireNonNull(kind);
        if (id == null || id.isBlank()) throw new IllegalArgumentException("粗胚需要非空 id");
        if (gridWidth < 1 || gridHeight < 1 || gridWidth > MAX_GRID || gridHeight > MAX_GRID) {
            throw new IllegalArgumentException("粗胚槽位网格须在 1.." + MAX_GRID + " 之间");
        }
        if (!Double.isFinite(baseCoefficient) || baseCoefficient < 0) {
            throw new IllegalArgumentException("粗胚系数必须是非负有限数");
        }
        if (!Double.isFinite(baseHeatCapacity) || baseHeatCapacity < 0) {
            throw new IllegalArgumentException("粗胚热容必须是非负有限数");
        }
        if (baseSamplePeriod < 0) throw new IllegalArgumentException("粗胚采样周期不能为负");
        if (!Double.isFinite(baseBeamRadius) || baseBeamRadius < 0) {
            throw new IllegalArgumentException("粗胚光束半宽必须是非负有限数");
        }
        Objects.requireNonNull(baseResponse, "baseResponse");
        Objects.requireNonNull(baseEmission, "baseEmission");
    }

    /** 以指定世界朝向把粗胚实例化为未加装小原件的基体。 */
    public OpticalPart basePart(Facing face, Facing turn) {
        return new OpticalPart(kind, face, turn, baseCoefficient, baseResponse, baseEmission,
                baseHeatCapacity, baseSamplePeriod, baseCapability, baseBeamRadius);
    }
}
