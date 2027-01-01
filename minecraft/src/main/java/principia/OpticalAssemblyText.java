package principia;

import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalBlank;
import industry.optics.assembly.OpticalConstruction;
import industry.optics.assembly.OpticalModifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 组装台与护目镜共用的中文名称和预览文字；只依赖核心目录，不持有游戏状态。 */
final class OpticalAssemblyText {
    private OpticalAssemblyText() {
    }

    static String blankName(String id) {
        return switch (id) {
            case "lens_blank" -> "透镜粗胚";
            case "filter_blank" -> "滤光片粗胚";
            case "mirror_blank" -> "反射镜粗胚";
            case "splitter_blank" -> "分光器粗胚";
            case "sensor_blank" -> "传感器粗胚";
            case "absorber_blank" -> "吸收体粗胚";
            case "processor_blank" -> "工艺头粗胚";
            case "source_blank" -> "光源粗胚";
            default -> id;
        };
    }

    static String modifierName(String id) {
        return switch (id) {
            case "uv_cut" -> "UV截止膜";
            case "ir_cut" -> "红外截止膜";
            case "uv_cut_fine" -> "精密UV截止膜";
            case "ir_cut_fine" -> "精密红外截止膜";
            case "anti_reflection" -> "增透膜";
            case "mirror_coating" -> "反射镀层";
            case "splitter_quarter" -> "1/4分光层";
            case "splitter_half" -> "1/2分光层";
            case "focus_short" -> "短焦补偿片";
            case "focus_long" -> "长焦补偿片";
            case "sensor_high" -> "高耦合探头";
            case "sensor_fast" -> "快速采样探头";
            case "thermal_mass" -> "储热体";
            case "capacity_medium" -> "中级工艺头芯";
            case "capacity_heavy" -> "重型工艺头芯";
            case "uv_emitter" -> "UV发射芯";
            case "cosine_modulator" -> "余弦调制层";
            default -> id;
        };
    }

    static String itemIdForBlank(String blankId) {
        return "optical_blank_" + blankId.replaceFirst("_blank$", "");
    }

    static String itemIdForModifier(String modifierId) {
        return "optical_modifier_" + modifierId;
    }

    static String bands(Spectrum spectrum) {
        String[] names = {"UV", "可见", "近红外", "中红外"};
        StringBuilder builder = new StringBuilder();
        int count = 0;
        for (int i = 0; i < Spectrum.BANDS; i++) {
            if (spectrum.band(i) > 1e-9) {
                if (count++ > 0) builder.append('/');
                builder.append(names[i]);
            }
        }
        if (count == 0) return "无";
        return count == Spectrum.BANDS ? "全通" : builder.toString();
    }

    static String propertyLine(OpticalPart part) {
        return switch (part.kind()) {
            case SOURCE -> String.format(Locale.ROOT, "档位 100%% · 发射 %s (%.0f W)",
                    bands(part.emission()), part.emission().total());
            case MIRROR -> String.format(Locale.ROOT, "反射 %.0f%%", part.coefficient() * 100);
            case SPLITTER -> String.format(Locale.ROOT, "反射 %.0f%% / 透射 %.0f%%",
                    part.coefficient() * 100, (1 - part.coefficient()) * 100);
            case FILTER -> String.format(Locale.ROOT, "通带 %s · 通带透射 %.0f%%",
                    bands(part.response()), maxBand(part.response()) * 100);
            case LENS -> String.format(Locale.ROOT, "焦距 %.2f m · 通带 %s",
                    part.coefficient(), bands(part.response()));
            case SENSOR -> String.format(Locale.ROOT, "耦合 %s · 每 %d 刻采样",
                    bands(part.response()), part.samplePeriodTicks());
            case ABSORBER -> String.format(Locale.ROOT, "热容 %.0f J/K", part.heatCapacityJPerK());
            case PROCESSOR -> String.format(Locale.ROOT, "能力 %s · 门槛 %.0f W / %.0f J",
                    part.capability().name(), part.capability().requiredPowerW(),
                    part.capability().requiredDoseJ());
        };
    }

    private static double maxBand(Spectrum spectrum) {
        double max = 0;
        for (int i = 0; i < Spectrum.BANDS; i++) max = Math.max(max, spectrum.band(i));
        return max;
    }

    static List<String> preview(OpticalConstruction construction, CompiledOpticalPart compiled) {
        List<String> lines = new ArrayList<>();
        OpticalBlank blank = OpticalAssemblies.blank(construction.blankId());
        lines.add("粗胚: " + blankName(blank.id()) + " · 网格 " + construction.gridWidth()
                + "×" + construction.gridHeight());
        lines.add("已装小原件: " + construction.modules().size() + " 件");
        for (int i = 0; i < construction.modules().size(); i++) {
            OpticalConstruction.PlacedModule module = construction.modules().get(i);
            OpticalModifier modifier = OpticalAssemblies.modifier(module.modifierId());
            lines.add("  " + (i + 1) + ". " + modifierName(modifier.id())
                    + "  " + modifier.width() + "×" + modifier.height()
                    + " @(" + module.x() + "," + module.y() + ")");
        }
        lines.add("构造记录: " + construction.blankId() + " ["
                + construction.modules().stream()
                .map(m -> m.modifierId() + "@" + m.x() + "," + m.y())
                .reduce((a, b) -> a + ", " + b).orElse("") + "]");
        if (compiled != null) {
            OpticalPart part = compiled.part();
            lines.add("编译结果: " + OpticalData.kindName(part.kind()));
            lines.add("  " + propertyLine(part));
            if (compiled.dynamic()) {
                lines.add("  周期性质: " + compiled.modulations().size() + " 层（稳态按平均响应）");
            }
            lines.add("  编译器版本: v" + compiled.compilerVersion());
        } else {
            lines.add("编译结果: 无效（请调整小原件布置）");
        }
        return lines;
    }
}
