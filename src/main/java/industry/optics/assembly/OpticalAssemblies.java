package industry.optics.assembly;

import industry.optics.Facing;
import java.util.ArrayList;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 粗胚和小原件的标准目录；数值是首个可玩版本，而非最终平衡。 */
public final class OpticalAssemblies {
    public static final int COMPILER_VERSION = 2;
    private static final Map<String, OpticalBlank> BLANKS;
    private static final Map<String, OpticalModifier> MODIFIERS;

    static {
        Map<String, OpticalBlank> blanks = new LinkedHashMap<>();

        // 透镜/滤光片：固定光输入/输出边缘插槽。
        EdgeSocket lw = socket("W0", EdgeSide.WEST, 0, 1, InterfaceDomain.OPTICAL);
        EdgeSocket le = socket("E0", EdgeSide.EAST, 0, 1, InterfaceDomain.OPTICAL);
        blanks.put("lens_blank", new OpticalBlank("lens_blank", OpticalPart.Kind.LENS, 4, 4,
                1.0, Spectrum.fill(0.9), Spectrum.ZERO, 0, 0, null, 0,
                List.of(lw, le), List.of(
                        port("optical_in", InterfaceDomain.OPTICAL, InterfaceDirection.INPUT, 1, lw),
                        port("optical_out", InterfaceDomain.OPTICAL, InterfaceDirection.OUTPUT, 1, le))));
        blanks.put("filter_blank", new OpticalBlank("filter_blank", OpticalPart.Kind.FILTER, 3, 3,
                0, Spectrum.fill(0.9), Spectrum.ZERO, 0, 0, null, 0,
                List.of(lw, le), List.of(
                        port("optical_in", InterfaceDomain.OPTICAL, InterfaceDirection.INPUT, 1, lw),
                        port("optical_out", InterfaceDomain.OPTICAL, InterfaceDirection.OUTPUT, 1, le))));

        // 反射镜/分光器：光端口双向。
        EdgeSocket mw = socket("W0", EdgeSide.WEST, 0, 1, InterfaceDomain.OPTICAL);
        EdgeSocket me = socket("E0", EdgeSide.EAST, 0, 1, InterfaceDomain.OPTICAL);
        blanks.put("mirror_blank", new OpticalBlank("mirror_blank", OpticalPart.Kind.MIRROR, 3, 3,
                0, Spectrum.ZERO, Spectrum.ZERO, 0, 0, null, 0,
                List.of(mw, me), List.of(
                        port("optical_a", InterfaceDomain.OPTICAL, InterfaceDirection.BIDIRECTIONAL, 1, mw),
                        port("optical_b", InterfaceDomain.OPTICAL, InterfaceDirection.BIDIRECTIONAL, 1, me))));
        EdgeSocket sn = socket("N0", EdgeSide.NORTH, 0, 1, InterfaceDomain.OPTICAL);
        blanks.put("splitter_blank", new OpticalBlank("splitter_blank", OpticalPart.Kind.SPLITTER, 4, 4,
                0, Spectrum.ZERO, Spectrum.ZERO, 0, 0, null, 0,
                List.of(mw, me, sn), List.of(
                        port("optical_a", InterfaceDomain.OPTICAL, InterfaceDirection.BIDIRECTIONAL, 1, mw),
                        port("optical_b", InterfaceDomain.OPTICAL, InterfaceDirection.BIDIRECTIONAL, 1, me),
                        port("optical_c", InterfaceDomain.OPTICAL, InterfaceDirection.BIDIRECTIONAL, 1, sn))));

        // 传感器粗胚额外提供空闲电源/信号插槽，供光电转换芯等跨引擎小原件使用。
        EdgeSocket sww = socket("W0", EdgeSide.WEST, 0, 1, InterfaceDomain.OPTICAL);
        EdgeSocket swe = socket("E0", EdgeSide.EAST, 0, 1, InterfaceDomain.OPTICAL);
        EdgeSocket swn = socket("N0", EdgeSide.NORTH, 0, 1,
                InterfaceDomain.POWER, InterfaceDomain.ELECTRICAL);
        EdgeSocket sws = socket("S0", EdgeSide.SOUTH, 0, 1,
                InterfaceDomain.ELECTRICAL, InterfaceDomain.POWER, InterfaceDomain.SIGNAL);
        blanks.put("sensor_blank", new OpticalBlank("sensor_blank", OpticalPart.Kind.SENSOR, 3, 3,
                0, Spectrum.fill(0.05), Spectrum.ZERO, 0, 10, null, 0,
                List.of(sww, swe, swn, sws), List.of(
                        port("optical_in", InterfaceDomain.OPTICAL, InterfaceDirection.INPUT, 1, sww),
                        port("optical_out", InterfaceDomain.OPTICAL, InterfaceDirection.OUTPUT, 1, swe))));

        EdgeSocket aw = socket("W0", EdgeSide.WEST, 0, 1, InterfaceDomain.OPTICAL);
        blanks.put("absorber_blank", new OpticalBlank("absorber_blank", OpticalPart.Kind.ABSORBER, 3, 3,
                0, Spectrum.ZERO, Spectrum.ZERO, 1000, 0, null, 0,
                List.of(aw), List.of(port("optical_in", InterfaceDomain.OPTICAL, InterfaceDirection.INPUT, 1, aw))));
        EdgeSocket pw = socket("W0", EdgeSide.WEST, 0, 1, InterfaceDomain.OPTICAL);
        blanks.put("processor_blank", new OpticalBlank("processor_blank", OpticalPart.Kind.PROCESSOR, 4, 4,
                0, Spectrum.ZERO, Spectrum.ZERO, 0, 0,
                new OpticalCapability("cut-thin", 20, 5), 0,
                List.of(pw), List.of(port("optical_in", InterfaceDomain.OPTICAL, InterfaceDirection.INPUT, 1, pw))));
        EdgeSocket owe = socket("E0", EdgeSide.EAST, 0, 1, InterfaceDomain.OPTICAL);
        blanks.put("source_blank", new OpticalBlank("source_blank", OpticalPart.Kind.SOURCE, 3, 3,
                0, Spectrum.ZERO, Spectrum.of(0, 100, 0, 0), 0, 0, null, 0.05,
                List.of(owe), List.of(port("optical_out", InterfaceDomain.OPTICAL, InterfaceDirection.OUTPUT, 1, owe))));
        BLANKS = Collections.unmodifiableMap(blanks);

        Map<String, OpticalModifier> modifiers = new LinkedHashMap<>();
        add(modifiers, new OpticalModifier("uv_cut", 2, 1, Set.of(OpticalPart.Kind.FILTER, OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleResponse(Spectrum.of(0, 1, 1, 1)))));
        add(modifiers, new OpticalModifier("ir_cut", 2, 1, Set.of(OpticalPart.Kind.FILTER, OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleResponse(Spectrum.of(1, 1, 0, 0)))));
        add(modifiers, new OpticalModifier("uv_cut_fine", 1, 1, Set.of(OpticalPart.Kind.FILTER, OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleResponse(Spectrum.of(0, 1, 1, 1)))));
        add(modifiers, new OpticalModifier("ir_cut_fine", 1, 1, Set.of(OpticalPart.Kind.FILTER, OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleResponse(Spectrum.of(1, 1, 0, 0)))));
        add(modifiers, new OpticalModifier("anti_reflection", 1, 1,
                Set.of(OpticalPart.Kind.FILTER, OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleResponse(Spectrum.fill(1.05)))));
        add(modifiers, new OpticalModifier("mirror_coating", 2, 1, Set.of(OpticalPart.Kind.MIRROR),
                List.of(new OpticalModifier.SetCoefficient(0.95))));
        add(modifiers, new OpticalModifier("splitter_quarter", 2, 1, Set.of(OpticalPart.Kind.SPLITTER),
                List.of(new OpticalModifier.SetCoefficient(0.25))));
        add(modifiers, new OpticalModifier("splitter_half", 2, 2, Set.of(OpticalPart.Kind.SPLITTER),
                List.of(new OpticalModifier.SetCoefficient(0.5))));
        add(modifiers, new OpticalModifier("focus_short", 1, 1, Set.of(OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleCoefficient(0.5))));
        add(modifiers, new OpticalModifier("focus_long", 1, 1, Set.of(OpticalPart.Kind.LENS),
                List.of(new OpticalModifier.ScaleCoefficient(2.0))));
        add(modifiers, new OpticalModifier("sensor_high", 1, 1, Set.of(OpticalPart.Kind.SENSOR),
                List.of(new OpticalModifier.ScaleResponse(Spectrum.fill(2.0)))));
        add(modifiers, new OpticalModifier("sensor_fast", 1, 1, Set.of(OpticalPart.Kind.SENSOR),
                List.of(new OpticalModifier.SetSamplePeriod(2))));
        add(modifiers, new OpticalModifier("thermal_mass", 2, 1, Set.of(OpticalPart.Kind.ABSORBER),
                List.of(new OpticalModifier.AddHeatCapacity(9000))));
        add(modifiers, new OpticalModifier("capacity_medium", 2, 2, Set.of(OpticalPart.Kind.PROCESSOR),
                List.of(new OpticalModifier.SetCapability(new OpticalCapability("cut-medium", 50, 20)))));
        add(modifiers, new OpticalModifier("capacity_heavy", 3, 2, Set.of(OpticalPart.Kind.PROCESSOR),
                List.of(new OpticalModifier.SetCapability(new OpticalCapability("cut-heavy", 80, 80)))));
        add(modifiers, new OpticalModifier("uv_emitter", 2, 1, Set.of(OpticalPart.Kind.SOURCE),
                List.of(new OpticalModifier.SetEmission(Spectrum.of(100, 0, 0, 0)))));
        add(modifiers, new OpticalModifier("cosine_modulator", 2, 2,
                Set.of(OpticalPart.Kind.FILTER, OpticalPart.Kind.LENS, OpticalPart.Kind.SENSOR),
                List.of(new OpticalModifier.AddResponseModulation(
                        new ResponseModulation(Spectrum.of(0, 0.05, 0, 0), 20, 0)))));
        add(modifiers, new OpticalModifier("photoelectric_core", 2, 2, Set.of(OpticalPart.Kind.SENSOR),
                List.of(),
                List.of(new InterfaceRequirement("optical_in", InterfaceDomain.OPTICAL,
                        InterfaceDirection.INPUT, 1)),
                List.of(new InterfaceProvision("power_in", InterfaceDomain.POWER,
                                InterfaceDirection.INPUT, 1, EdgeSide.NORTH),
                        new InterfaceProvision("electrical_out", InterfaceDomain.ELECTRICAL,
                                InterfaceDirection.OUTPUT, 1, EdgeSide.SOUTH)),
                List.of(new InterfaceTransfer("photoelectric", "optical_to_electrical",
                        List.of("optical_in"), List.of("electrical_out"), "power_in", 0.7,
                        "linear_threshold"))));
        MODIFIERS = Collections.unmodifiableMap(modifiers);
    }

    private OpticalAssemblies() {
    }

    private static void add(Map<String, OpticalModifier> map, OpticalModifier modifier) {
        if (map.put(modifier.id(), modifier) != null) {
            throw new IllegalStateException("重复的小原件 id: " + modifier.id());
        }
    }

    private static EdgeSocket socket(String id, EdgeSide side, int offset, int grade,
                                     InterfaceDomain... accepts) {
        return new EdgeSocket(id, side, offset, Set.of(accepts), grade);
    }

    private static InterfacePort port(String role, InterfaceDomain domain, InterfaceDirection direction,
                                      int grade, EdgeSocket socket) {
        return new InterfacePort(role, domain, direction, grade, socket.id(), socket.side(), socket.offset());
    }

    public static OpticalBlank blank(String id) {
        OpticalBlank blank = BLANKS.get(id);
        if (blank == null) throw new IllegalArgumentException("未知光学粗胚: " + id);
        return blank;
    }

    public static OpticalModifier modifier(String id) {
        OpticalModifier modifier = MODIFIERS.get(id);
        if (modifier == null) throw new IllegalArgumentException("未知光学小原件: " + id);
        return modifier;
    }

    public static Collection<OpticalBlank> blanks() {
        return BLANKS.values();
    }

    public static Collection<OpticalModifier> modifiers() {
        return MODIFIERS.values();
    }

    public static OpticalAssembly assemble(String blankId, List<OpticalAssembly.Placement> placements) {
        return new OpticalAssembly(blank(blankId), placements);
    }

    /** 按构造记录从当前目录重建装配；用于旧存档重新编译和方块按实际朝向编译。 */
    public static OpticalAssembly reconstruct(OpticalConstruction construction) {
        OpticalBlank blank = blank(construction.blankId());
        if (blank.gridWidth() != construction.gridWidth() || blank.gridHeight() != construction.gridHeight()) {
            throw new IllegalArgumentException("构造记录网格与粗胚 " + blank.id() + " 不一致");
        }
        List<OpticalAssembly.Placement> placements = new ArrayList<>();
        for (OpticalConstruction.PlacedModule module : construction.modules()) {
            placements.add(new OpticalAssembly.Placement(modifier(module.modifierId()), module.x(), module.y()));
        }
        OpticalAssembly assembly = new OpticalAssembly(blank, placements);
        if (!construction.bindings().isEmpty()
                && !assembly.construction().bindings().equals(construction.bindings())) {
            throw new IllegalArgumentException("构造记录的接口绑定与当前目录解析结果不一致");
        }
        return assembly;
    }

    /** 面板预览、物品展示和未指定朝向时使用的规范朝向。 */
    public static Facing defaultFace(OpticalBlank blank) {
        return switch (blank.kind()) {
            case ABSORBER, PROCESSOR -> null;
            default -> Facing.POS_X;
        };
    }

    public static Facing defaultTurn(OpticalBlank blank) {
        return switch (blank.kind()) {
            case MIRROR -> Facing.POS_Z;
            case SPLITTER -> Facing.POS_Y;
            default -> null;
        };
    }

    public static CompiledOpticalPart compile(OpticalConstruction construction) {
        OpticalBlank blank = blank(construction.blankId());
        return reconstruct(construction).compile(defaultFace(blank), defaultTurn(blank));
    }

    /** 供测试与调试快速验证朝向是否合法；不会注册任何新对象。 */
    public static OpticalPart basePart(String blankId, Facing face, Facing turn) {
        return blank(blankId).basePart(face, turn);
    }
}
