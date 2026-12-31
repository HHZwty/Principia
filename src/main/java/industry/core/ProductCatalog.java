package industry.core;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToDoubleFunction;

import industry.core.Workpiece.Material;
import static industry.core.ProductCatalog.Property.*;

/**
 * 出料验收。物品身份只取决于当前实测值，可对同一份工件反复测量。
 * 规则按列表顺序优先匹配。工厂内部保留实测尺寸，只有出厂时才按标准质量分件。
 */
public record ProductCatalog(List<Spec> rules, Map<String, Standard> standards) {
    public ProductCatalog(List<Spec> rules) {
        this(rules, Map.of());
    }

    public ProductCatalog {
        rules = List.copyOf(rules);
        standards = Map.copyOf(standards);
        for (Spec rule : rules) {
            Standard unit = standards.get(rule.itemId());
            if (unit != null && unit.material() != rule.material())
                throw new IllegalArgumentException("material mismatch: " + rule.itemId());
        }
    }

    /** 标准件只存 ID 和数量。重新进料时按件还原，禁止把一叠当成一件超长板。 */
    public record Standard(Material material, long unitMg, double widthM, double thicknessM) {
        public Standard {
            Objects.requireNonNull(material);
            if (unitMg <= 0 || !(widthM > 0 && thicknessM > 0 && Double.isFinite(widthM*thicknessM)))
                throw new IllegalArgumentException("invalid product dimensions or mass");
            if (make(material, unitMg, widthM, thicknessM).massMg() != unitMg)
                throw new IllegalArgumentException("inexact standard mass");
        }

        private static Workpiece make(Material material, long mg, double width, double thickness) {
            double length = (mg / 1_000_000.0) / (material.density * width * thickness);
            return new Workpiece(material, width, thickness, length, 20);
        }

        public Workpiece one() {
            return make(material, unitMg, widthM, thicknessM);
        }
    }

    public enum Property {
        WIDTH_M(Workpiece::width),
        THICKNESS_M(Workpiece::thickness),
        LENGTH_M(Workpiece::length),
        TEMPERATURE_C(Workpiece::temperatureC),
        MASS_KG(Workpiece::mass),
        PARTICLE_SIZE_M(Workpiece::particleSize),
        STRENGTH_PA(Workpiece::strength);

        private final ToDoubleFunction<Workpiece> getter;

        Property(ToDoubleFunction<Workpiece> getter) {
            this.getter = getter;
        }

        public double measure(Workpiece piece) {
            return getter.applyAsDouble(piece);
        }
    }

    /** 默认闭区间。连续的厚度等级使用左闭右开区间，边界值归入较厚的一档。 */
    public record Range(double min, double max, boolean includeMax) {
        public Range(double min, double max) {
            this(min,max,true);
        }

        public Range {
            if (!(min <= max) || (!includeMax && min == max)
                    || min == Double.POSITIVE_INFINITY || max == Double.NEGATIVE_INFINITY)
                throw new IllegalArgumentException("无效的验收区间");
        }

        public boolean contains(double value) {
            if (!includeMax) return Double.isFinite(value) && value >= min && value < max;
            // 仅补偿浮点计算的末位误差，制造公差由规格本身给出。
            double epsilon = 16 * Math.ulp(value);
            return Double.isFinite(value) && value >= min - epsilon && value <= max + epsilon;
        }
    }

    public record Spec(String itemId, Material material, Map<Property, Range> limits) {
        public Spec {
            Objects.requireNonNull(material);
            if (!itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                throw new IllegalArgumentException("物品 ID 需要 namespace:path 格式");
            limits = Map.copyOf(limits);
            if (limits.isEmpty()) throw new IllegalArgumentException("规格至少需要一个验收参数");
        }

        public boolean matches(Workpiece piece) {
            if (piece.material() != material) return false;
            for (var limit : limits.entrySet()) {
                if (!limit.getValue().contains(limit.getKey().measure(piece))) return false;
            }
            return true;
        }
    }

    public Optional<String> classify(Workpiece piece) {
        Objects.requireNonNull(piece);
        for (Spec rule : rules) if (rule.matches(piece)) return Optional.of(rule.itemId());
        return Optional.empty();
    }

    /** 示例规格，尺寸以米填写。可在装配 Workshop 时整体替换。 */
    public static ProductCatalog defaults() {
        return new ProductCatalog(List.of(
                iron("thick_iron_plate", .010, .030),
                iron("iron_plate", .003, .010),
                iron("thin_iron_plate", .0005, .003),
                iron("iron_foil", .00005, .0005),
                iron("ultrathin_iron_foil", 0, .00005),
                new Spec("industry:steel_plate_20mm", Material.STEEL, Map.of(
                        THICKNESS_M, new Range(0.0195, 0.0205),
                        WIDTH_M, new Range(0.099, 0.101),
                        LENGTH_M, new Range(1.21, 1.29),
                        TEMPERATURE_C, new Range(0, 1150))),
                new Spec("industry:steel_plate_10mm", Material.STEEL, Map.of(
                        THICKNESS_M, new Range(0.0097, 0.0103),
                        WIDTH_M, new Range(0.099, 0.101),
                        LENGTH_M, new Range(2.42, 2.58),
                        TEMPERATURE_C, new Range(0, 1150))),
                new Spec("industry:fine_ore", Material.ORE, Map.of(
                        PARTICLE_SIZE_M, new Range(0, 0.005))),
                new Spec("industry:crushed_ore", Material.ORE, Map.of(
                        PARTICLE_SIZE_M, new Range(0.005, 0.025)))
        ), Map.of(
                "minecraft:iron_ingot", new Standard(Material.IRON, 1_000_000, .04, .031),
                "principia:thick_iron_plate", new Standard(Material.IRON, 1_000_000, .04, .015),
                "principia:iron_plate", new Standard(Material.IRON, 500_000, .04, .005),
                "principia:thin_iron_plate", new Standard(Material.IRON, 250_000, .04, .002),
                "principia:iron_foil", new Standard(Material.IRON, 50_000, .04, .00025),
                "principia:ultrathin_iron_foil", new Standard(Material.IRON, 10_000, .04, .000025),
                "industry:steel_plate_20mm", new Standard(Material.STEEL, 19_625_000, .1, .02),
                "industry:steel_plate_10mm", new Standard(Material.STEEL, 19_625_000, .1, .01),
                "industry:fine_ore", new Standard(Material.ORE, 1_000_000, .1, .003),
                "industry:crushed_ore", new Standard(Material.ORE, 1_000_000, .1, .015)
        ));
    }

    private static Spec iron(String name, double min, double max) {
        return new Spec("principia:" + name, Material.IRON,
                Map.of(THICKNESS_M, new Range(min, max, false)));
    }
}
