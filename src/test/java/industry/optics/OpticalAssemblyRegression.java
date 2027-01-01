package industry.optics;

import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalAssembly;
import industry.optics.assembly.OpticalModifier;
import industry.optics.assembly.OpticalAssemblyIO;
import industry.optics.assembly.OpticalConstruction;
import industry.optics.assembly.ResponseModulation;
import java.util.List;
import java.util.Set;

/** 光学组装：槽位占用、编译、函数描述符与接入现有求解器。 */
public final class OpticalAssemblyRegression {
    private static final Facing POS_X = Facing.POS_X;
    private static final Facing NEG_X = Facing.NEG_X;
    private static int passed;

    public static void main(String[] args) {
        run("slot-grid", () -> {
            OpticalAssembly assembly = OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("ir_cut"), 0, 1)));
            CompiledOpticalPart compiled = assembly.compile(POS_X, null);
            check(compiled.part().kind() == OpticalPart.Kind.FILTER, "kind");
            check(compiled.construction().blankId().equals("filter_blank"), "construction blank");
            check(compiled.construction().modules().size() == 2, "construction modules");
            check(compiled.construction().modules().get(0).modifierId().equals("uv_cut"), "order");
            check(compiled.part().response().closeTo(Spectrum.of(0, 0.9, 0, 0), 1e-9),
                    "uv/ir cut response " + compiled.part().response());
            // 同一种子、不同摆放顺序必须确定性编译。
            CompiledOpticalPart reordered = OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("ir_cut"), 0, 1),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 0, 0)))
                    .compile(POS_X, null);
            check(reordered.part().equals(compiled.part()), "deterministic part");
            check(reordered.construction().equals(compiled.construction()), "deterministic construction");
            expectReject(() -> OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 1, 0))), "overlap");
            expectReject(() -> OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 2, 0))), "bounds");
            expectReject(() -> OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("mirror_coating"), 0, 0))), "wrong kind");
        });
        run("compiled-optical-world", () -> {
            CompiledOpticalPart filter = OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("ir_cut"), 0, 1)))
                    .compile(POS_X, null);
            OpticalWorld world = new OpticalWorld();
            world.place(new industry.core.Pos(0, 0, 0), OpticalPart.source(POS_X, Spectrum.of(100, 100, 100, 100)));
            world.place(new industry.core.Pos(1, 0, 0), filter.part());
            world.place(new industry.core.Pos(2, 0, 0), OpticalPart.absorber(1000));
            world.tick();
            OpticalWorld.Reading reading = world.read(new industry.core.Pos(2, 0, 0)).orElseThrow();
            check(reading.incident().closeTo(Spectrum.of(0, 90, 0, 0), 1e-6),
                    "filtered incident " + reading.incident());
            check(world.balance().conserved(1e-9), "conservation");
        });
        run("lens-modulation", () -> {
            CompiledOpticalPart lens = OpticalAssemblies.assemble("lens_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("anti_reflection"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("focus_short"), 1, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("cosine_modulator"), 0, 1)))
                    .compile(POS_X, null);
            check(java.lang.Math.abs(lens.part().coefficient() - 0.5) < 1e-9, "focal scaled");
            check(lens.dynamic(), "dynamic flag");
            check(lens.modulations().size() == 1, "modulation count");
            check(java.lang.Math.abs(lens.responseAt(0).visible() - 0.995) < 1e-9,
                    "cosine peak " + lens.responseAt(0));
            check(java.lang.Math.abs(lens.responseAt(10).visible() - 0.895) < 1e-9,
                    "cosine trough " + lens.responseAt(10));
            double sum = 0;
            for (int tick = 0; tick < 20; tick++) sum += lens.responseAt(tick).visible();
            check(java.lang.Math.abs(sum / 20 - lens.part().response().visible()) < 1e-9,
                    "cosine mean");
            for (int tick = 0; tick < 40; tick++) {
                Spectrum response = lens.responseAt(tick);
                check(response.allAtMost(1.0) && !response.isZero(), "bounded response");
            }
        });
        run("catalog-orientations", () -> {
            CompiledOpticalPart mirror = OpticalAssemblies.assemble("mirror_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("mirror_coating"), 0, 0)))
                    .compile(POS_X, Facing.POS_Z);
            check(java.lang.Math.abs(mirror.part().coefficient() - 0.95) < 1e-9, "mirror coating");
            check(mirror.part().turn() == Facing.POS_Z, "mirror turn");
            CompiledOpticalPart splitter = OpticalAssemblies.assemble("splitter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("splitter_quarter"), 0, 0)))
                    .compile(POS_X, Facing.POS_Y);
            check(java.lang.Math.abs(splitter.part().coefficient() - 0.25) < 1e-9, "splitter ratio");
            CompiledOpticalPart source = OpticalAssemblies.assemble("source_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_emitter"), 0, 0)))
                    .compile(POS_X, null);
            check(source.part().emission().closeTo(Spectrum.of(100, 0, 0, 0), 1e-9), "source spectrum");
            CompiledOpticalPart sensor = OpticalAssemblies.assemble("sensor_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("sensor_high"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("sensor_fast"), 1, 0)))
                    .compile(POS_X, null);
            check(java.lang.Math.abs(sensor.part().response().visible() - 0.1) < 1e-9, "sensor coupling");
            check(sensor.part().samplePeriodTicks() == 2, "sensor period");
            CompiledOpticalPart processor = OpticalAssemblies.assemble("processor_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("capacity_heavy"), 0, 0)))
                    .compile(null, null);
            check(processor.part().capability().name().equals("cut-heavy"), "processor capability");
            CompiledOpticalPart absorber = OpticalAssemblies.assemble("absorber_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("thermal_mass"), 0, 0)))
                    .compile(null, null);
            check(java.lang.Math.abs(absorber.part().heatCapacityJPerK() - 10000) < 1e-9, "absorber heat");
            expectReject(() -> OpticalAssemblies.assemble("splitter_blank", List.of())
                    .compile(POS_X, POS_X), "collinear splitter orientation");
        });
        run("compiled-snapshot-roundtrip", () -> {
            CompiledOpticalPart original = OpticalAssemblies.assemble("lens_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("anti_reflection"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("focus_short"), 1, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("cosine_modulator"), 0, 1)))
                    .compile(POS_X, null);
            try {
                byte[] encoded = OpticalAssemblyIO.encode(original);
                CompiledOpticalPart decoded = OpticalAssemblyIO.decode(encoded);
                check(decoded.part().equals(original.part()), "snapshot part");
                check(decoded.modulations().equals(original.modulations()), "snapshot modulations");
                check(decoded.construction().equals(original.construction()), "snapshot construction");
                check(decoded.compilerVersion() == original.compilerVersion(), "snapshot compiler");
                boolean truncated = false;
                try {
                    OpticalAssemblyIO.decode(java.util.Arrays.copyOf(encoded, encoded.length - 3));
                } catch (java.io.IOException expected) {
                    truncated = true;
                }
                check(truncated, "truncated snapshot accepted");
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        });
        run("modulation-invariants", () -> {
            expectReject(() -> new ResponseModulation(Spectrum.fill(0.1), 1, 0), "period 1");
            OpticalConstruction construction = OpticalAssemblies.assemble("filter_blank", List.of()).construction();
            OpticalPart tooStrong = OpticalPart.filter(POS_X, Spectrum.fill(0.9));
            expectReject(() -> new CompiledOpticalPart(tooStrong,
                    List.of(new ResponseModulation(Spectrum.fill(0.2), 20, 0)), construction, 1),
                    "malformed compiled part");
            expectReject(() -> new OpticalConstruction("filter_blank",
                    List.of(new OpticalConstruction.PlacedModule("uv_cut", 3, 0)), 3, 3), "construction bounds");
            expectReject(() -> new OpticalConstruction("filter_blank",
                    List.of(new OpticalConstruction.PlacedModule("uv_cut", 0, 0),
                            new OpticalConstruction.PlacedModule("ir_cut", 0, 0)), 3, 3),
                    "construction duplicate cell");
            CompiledOpticalPart sensorMod = OpticalAssemblies.assemble("sensor_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("cosine_modulator"), 0, 0)))
                    .compile(POS_X, null);
            check(sensorMod.dynamic(), "sensor modulation dynamic");
            check(java.lang.Math.abs(sensorMod.responseAt(0).visible() - 0.1) < 1e-9,
                    "sensor modulation peak " + sensorMod.responseAt(0));
        });
        run("effects-and-order", () -> {
            OpticalModifier setResponse = new OpticalModifier("set_response", 1, 1,
                    Set.of(OpticalPart.Kind.FILTER),
                    List.of(new OpticalModifier.SetResponse(Spectrum.fill(0.8))));
            OpticalModifier scaleResponse = new OpticalModifier("scale_response", 1, 1,
                    Set.of(OpticalPart.Kind.FILTER),
                    List.of(new OpticalModifier.ScaleResponse(Spectrum.fill(0.5))));
            CompiledOpticalPart set = new OpticalAssembly(OpticalAssemblies.blank("filter_blank"), List.of(
                    new OpticalAssembly.Placement(setResponse, 0, 0))).compile(POS_X, null);
            check(set.part().response().closeTo(Spectrum.fill(0.8), 1e-9), "SetResponse");
            OpticalPart orderedA = new OpticalAssembly(OpticalAssemblies.blank("filter_blank"), List.of(
                    new OpticalAssembly.Placement(scaleResponse, 0, 0),
                    new OpticalAssembly.Placement(setResponse, 1, 0))).compile(POS_X, null).part();
            OpticalPart orderedB = new OpticalAssembly(OpticalAssemblies.blank("filter_blank"), List.of(
                    new OpticalAssembly.Placement(setResponse, 0, 0),
                    new OpticalAssembly.Placement(scaleResponse, 1, 0))).compile(POS_X, null).part();
            check(orderedA.response().closeTo(Spectrum.fill(0.8), 1e-9), "row-major order scale then set");
            check(orderedB.response().closeTo(Spectrum.fill(0.4), 1e-9), "row-major order set then scale");

            OpticalModifier emit = new OpticalModifier("emit", 1, 1, Set.of(OpticalPart.Kind.SOURCE),
                    List.of(new OpticalModifier.ScaleEmission(Spectrum.fill(0.5)),
                            new OpticalModifier.SetBeamRadius(0.2)));
            CompiledOpticalPart source = new OpticalAssembly(OpticalAssemblies.blank("source_blank"), List.of(
                    new OpticalAssembly.Placement(emit, 0, 0))).compile(POS_X, null);
            check(source.part().emission().closeTo(Spectrum.of(0, 50, 0, 0), 1e-9), "ScaleEmission");
            check(java.lang.Math.abs(source.part().beamRadiusM() - 0.2) < 1e-9, "SetBeamRadius");

            OpticalModifier heat = new OpticalModifier("heat", 1, 1, Set.of(OpticalPart.Kind.ABSORBER),
                    List.of(new OpticalModifier.SetHeatCapacity(2500)));
            CompiledOpticalPart absorber = new OpticalAssembly(OpticalAssemblies.blank("absorber_blank"), List.of(
                    new OpticalAssembly.Placement(heat, 0, 0))).compile(null, null);
            check(java.lang.Math.abs(absorber.part().heatCapacityJPerK() - 2500) < 1e-9, "SetHeatCapacity");

            OpticalModifier cap = new OpticalModifier("cap", 1, 1, Set.of(OpticalPart.Kind.PROCESSOR),
                    List.of(new OpticalModifier.SetCapability(new OpticalCapability("test-cut", 10, 1))));
            CompiledOpticalPart processor = new OpticalAssembly(OpticalAssemblies.blank("processor_blank"), List.of(
                    new OpticalAssembly.Placement(cap, 0, 0))).compile(null, null);
            check(processor.part().capability().name().equals("test-cut"), "SetCapability");

            OpticalModifier period = new OpticalModifier("period", 1, 1, Set.of(OpticalPart.Kind.SENSOR),
                    List.of(new OpticalModifier.SetSamplePeriod(3)));
            CompiledOpticalPart sensor = new OpticalAssembly(OpticalAssemblies.blank("sensor_blank"), List.of(
                    new OpticalAssembly.Placement(period, 0, 0))).compile(POS_X, null);
            check(sensor.part().samplePeriodTicks() == 3, "SetSamplePeriod");
        });
        run("reconstruct-and-default-orientation", () -> {
            OpticalAssembly assembly = OpticalAssemblies.assemble("filter_blank", List.of(
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("uv_cut"), 0, 0),
                    new OpticalAssembly.Placement(OpticalAssemblies.modifier("ir_cut"), 0, 1)));
            CompiledOpticalPart compiled = assembly.compile(POS_X, null);
            OpticalConstruction construction = compiled.construction();
            OpticalAssembly rebuilt = OpticalAssemblies.reconstruct(construction);
            check(rebuilt.blank().id().equals("filter_blank"), "reconstruct blank");
            check(rebuilt.placements().size() == 2, "reconstruct placements");
            check(OpticalAssemblies.compile(construction).part().equals(compiled.part()), "reconstruct compile");
            expectReject(() -> OpticalAssemblies.reconstruct(
                    new OpticalConstruction("filter_blank", List.of(
                            new OpticalConstruction.PlacedModule("missing", 0, 0)), 3, 3)),
                    "unknown modifier in construction");
        });
        run("compiled-rejects-invalid", () -> {
            OpticalModifier overUnity = new OpticalModifier("over", 1, 1,
                    Set.of(OpticalPart.Kind.FILTER),
                    List.of(new OpticalModifier.ScaleResponse(Spectrum.fill(2))));
            OpticalAssembly bad = new OpticalAssembly(OpticalAssemblies.blank("filter_blank"), List.of(
                    new OpticalAssembly.Placement(overUnity, 0, 0)));
            expectReject(() -> bad.compile(POS_X, null), "over-unity response");
            OpticalModifier modulate = new OpticalModifier("mod", 1, 1,
                    Set.of(OpticalPart.Kind.FILTER),
                    List.of(new OpticalModifier.AddResponseModulation(
                            new ResponseModulation(Spectrum.fill(0.5), 20, 0))));
            OpticalAssembly badMod = new OpticalAssembly(OpticalAssemblies.blank("filter_blank"), List.of(
                    new OpticalAssembly.Placement(modulate, 0, 0)));
            expectReject(() -> badMod.compile(POS_X, null), "modulation out of range");
            OpticalModifier wrong = new OpticalModifier("wrong", 1, 1,
                    Set.of(OpticalPart.Kind.ABSORBER),
                    List.of(new OpticalModifier.AddResponseModulation(
                            new ResponseModulation(Spectrum.fill(0.1), 20, 0))));
            OpticalAssembly wrongAssembly = new OpticalAssembly(OpticalAssemblies.blank("absorber_blank"), List.of(
                    new OpticalAssembly.Placement(wrong, 0, 0)));
            expectReject(() -> wrongAssembly.compile(null, null), "modulation on absorber");
        });
        System.out.println(passed + " optical assembly cases passed");
    }

    private static void run(String name, Runnable check) {
        try {
            check.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (RuntimeException | AssertionError failure) {
            throw new AssertionError(name + " failed", failure);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void expectReject(Runnable action, String label) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("expected rejection: " + label);
    }
}
