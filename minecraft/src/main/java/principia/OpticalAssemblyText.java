package principia;

import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.EdgeSide;
import industry.optics.assembly.EdgeSocket;
import industry.optics.assembly.InterfaceDirection;
import industry.optics.assembly.InterfaceDomain;
import industry.optics.assembly.InterfacePort;
import industry.optics.assembly.InterfaceProvision;
import industry.optics.assembly.InterfaceRequirement;
import industry.optics.assembly.InterfaceTransfer;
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
            case "photoelectric_core" -> "光电转换芯";
            default -> id;
        };
    }

    static String itemIdForBlank(String blankId) {
        return "optical_blank_" + blankId.replaceFirst("_blank$", "");
    }

    static String itemIdForModifier(String modifierId) {
        return "optical_modifier_" + modifierId;
    }

    static String domainName(InterfaceDomain domain) {
        return switch (domain) {
            case OPTICAL -> "光";
            case ELECTRICAL -> "电";
            case MECHANICAL -> "机";
            case POWER -> "源";
            case THERMAL -> "热";
            case SIGNAL -> "信";
        };
    }

    static String directionName(InterfaceDirection direction) {
        return switch (direction) {
            case INPUT -> "入";
            case OUTPUT -> "出";
            case BIDIRECTIONAL -> "双";
        };
    }

    static String sideName(EdgeSide side) {
        return switch (side) {
            case NORTH -> "北";
            case EAST -> "东";
            case SOUTH -> "南";
            case WEST -> "西";
        };
    }

    static String sourceName(String source) {
        if ("blank".equals(source)) return "粗胚";
        return modifierName(source);
    }

    /**
     * 传感器内部仍保存绝对 tick 用于调度/存档；界面只显示相对采样时间，
     * 避免长期运行的机器显示越来越大的“第 N 刻”。
     */
    static String sampleAgeText(long ageTicks) {
        if (ageTicks <= 0) return "刚刚采样";
        double seconds = ageTicks / 20.0;
        if (seconds < 10) return String.format(Locale.ROOT, "采样于 %.1f 秒前", seconds);
        long wholeSeconds = (long) seconds;
        if (wholeSeconds < 60) return "采样于 " + wholeSeconds + " 秒前";
        long minutes = wholeSeconds / 60;
        long restSeconds = wholeSeconds % 60;
        if (minutes < 60) {
            return restSeconds == 0
                    ? "采样于 " + minutes + " 分钟前"
                    : "采样于 " + minutes + " 分 " + restSeconds + " 秒前";
        }
        long hours = minutes / 60;
        long restMinutes = minutes % 60;
        if (hours < 24) {
            return restMinutes == 0
                    ? "采样于 " + hours + " 小时前"
                    : "采样于 " + hours + " 小时 " + restMinutes + " 分前";
        }
        return "采样于 " + (hours / 24) + " 天前";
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

    static String portText(InterfacePort port) {
        return port.role() + "[" + domainName(port.domain()) + "/" + directionName(port.direction())
                + "/" + port.grade() + "级 @" + sideName(port.side()) + " " + port.socketId() + "]";
    }

    static String requirementText(InterfaceRequirement requirement) {
        return requirement.role() + "[" + domainName(requirement.domain()) + "/"
                + directionName(requirement.direction()) + "/≥" + requirement.minGrade() + "级]";
    }

    static String provisionText(InterfaceProvision provision) {
        return provision.role() + "[" + domainName(provision.domain()) + "/"
                + directionName(provision.direction()) + "/" + provision.grade() + "级"
                + (provision.preferredSide() == null ? "" : " · 优先" + sideName(provision.preferredSide()))
                + "]";
    }

    static String edgeSocketText(EdgeSocket socket) {
        StringBuilder accepts = new StringBuilder();
        for (InterfaceDomain domain : InterfaceDomain.values()) {
            if (!socket.accepts().contains(domain)) continue;
            if (accepts.length() > 0) accepts.append('/');
            accepts.append(domainName(domain));
        }
        return socket.id() + "[" + accepts + "/" + socket.grade() + "级]";
    }

    static String transferText(InterfaceTransfer transfer) {
        return transfer.kind() + " (" + String.join(",", transfer.inputRoles()) + "→"
                + String.join(",", transfer.outputRoles()) + ")"
                + (transfer.energyRole() == null ? "" : " · 能量 " + transfer.energyRole())
                + String.format(Locale.ROOT, " · 效率 %.0f%%", transfer.efficiency() * 100)
                + " · " + transfer.function();
    }

    static String bindingText(OpticalConstruction.PortBinding binding) {
        return binding.role() + "@" + binding.socketId() + "←" + sourceName(binding.source());
    }

    /** 当前选中/目录中小原件的边缘接口需求与提供；没有边缘接口时返回空列表。 */
    static List<String> modifierRequirementLines(OpticalModifier modifier) {
        List<String> lines = new ArrayList<>();
        if (!modifier.requires().isEmpty()) {
            StringBuilder builder = new StringBuilder("需要接口: ");
            for (int i = 0; i < modifier.requires().size(); i++) {
                if (i > 0) builder.append("; ");
                builder.append(requirementText(modifier.requires().get(i)));
            }
            lines.add(builder.toString());
        }
        if (!modifier.provides().isEmpty()) {
            StringBuilder builder = new StringBuilder("提供接口: ");
            for (int i = 0; i < modifier.provides().size(); i++) {
                if (i > 0) builder.append("; ");
                builder.append(provisionText(modifier.provides().get(i)));
            }
            lines.add(builder.toString());
        }
        return lines;
    }

    /** 目录物品提示用：需求、提供与转换声明。 */
    static List<String> modifierInterfaceLines(OpticalModifier modifier) {
        List<String> lines = new ArrayList<>(modifierRequirementLines(modifier));
        for (InterfaceTransfer transfer : modifier.transfers()) {
            lines.add("转换: " + transferText(transfer));
        }
        return lines;
    }

    static List<String> compiledInterfaceLines(CompiledOpticalPart compiled) {
        List<String> lines = new ArrayList<>();
        for (InterfacePort port : compiled.interfaces()) {
            lines.add("接口: " + portText(port));
        }
        for (InterfaceTransfer transfer : compiled.transfers()) {
            lines.add("转换: " + transferText(transfer));
        }
        return lines;
    }

    static List<String> preview(OpticalConstruction construction, CompiledOpticalPart compiled) {
        List<String> lines = new ArrayList<>();
        OpticalBlank blank = OpticalAssemblies.blank(construction.blankId());
        lines.add("粗胚: " + blankName(blank.id()) + " · 网格 " + construction.gridWidth()
                + "×" + construction.gridHeight() + " · 已装 " + construction.modules().size() + " 件");
        if (!blank.edgeSockets().isEmpty()) {
            java.util.Map<String, String> boundRoles = new java.util.HashMap<>();
            for (InterfacePort port : blank.basePorts()) boundRoles.put(port.socketId(), port.role());
            for (OpticalConstruction.PortBinding binding : construction.bindings()) {
                boundRoles.put(binding.socketId(), binding.role());
            }
            if (compiled != null) {
                for (InterfacePort port : compiled.interfaces()) boundRoles.put(port.socketId(), port.role());
            }
            StringBuilder sockets = new StringBuilder("边缘插槽: ");
            for (int i = 0; i < blank.edgeSockets().size(); i++) {
                if (i > 0) sockets.append("; ");
                EdgeSocket socket = blank.edgeSockets().get(i);
                String role = boundRoles.get(socket.id());
                sockets.append(socket.id()).append('=').append(role == null ? "空闲" : role)
                        .append(' ').append(edgeSocketText(socket));
            }
            lines.add(sockets.toString());
        }
        for (int i = 0; i < construction.modules().size(); i++) {
            OpticalConstruction.PlacedModule module = construction.modules().get(i);
            OpticalModifier modifier = OpticalAssemblies.modifier(module.modifierId());
            lines.add("  " + (i + 1) + ". " + modifierName(modifier.id())
                    + "  " + modifier.width() + "×" + modifier.height()
                    + " @(" + module.x() + "," + module.y() + ")");
        }
        if (!construction.bindings().isEmpty()) {
            StringBuilder bindings = new StringBuilder("接口绑定: ");
            for (int i = 0; i < construction.bindings().size(); i++) {
                if (i > 0) bindings.append("; ");
                bindings.append(bindingText(construction.bindings().get(i)));
            }
            lines.add(bindings.toString());
        }
        if (compiled != null) {
            if (!compiled.interfaces().isEmpty()) {
                StringBuilder interfaces = new StringBuilder("接口: ");
                for (int i = 0; i < compiled.interfaces().size(); i++) {
                    if (i > 0) interfaces.append("; ");
                    interfaces.append(portText(compiled.interfaces().get(i)));
                }
                lines.add(interfaces.toString());
            }
            for (InterfaceTransfer transfer : compiled.transfers()) {
                lines.add("转换: " + transferText(transfer));
            }
            OpticalPart part = compiled.part();
            lines.add("结果: " + OpticalData.kindName(part.kind()) + " · " + propertyLine(part)
                    + " · v" + compiled.compilerVersion());
            if (compiled.dynamic()) {
                lines.add("周期性质: " + compiled.modulations().size() + " 层（稳态按平均响应）");
            }
        } else {
            lines.add("编译结果: 无效（请调整小原件或边缘插槽）");
        }
        return lines;
    }
}
