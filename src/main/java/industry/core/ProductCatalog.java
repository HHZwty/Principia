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
 * 规则按列表顺序优先匹配，建议窄规格在前。一个 ID 对应一件实物或一批散料，
 * 接入游戏时需把 Workpiece 一起写入物品数据，不能用标准尺寸重建实物。
 */
public record ProductCatalog(List<Spec> rules) {
    public ProductCatalog {
        rules = List.copyOf(rules);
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

    /** 闭区间。可用无穷端点表示单边公差。 */
    public record Range(double min, double max) {
        public Range {
            if (!(min <= max) || min == Double.POSITIVE_INFINITY || max == Double.NEGATIVE_INFINITY)
                throw new IllegalArgumentException("无效的验收区间");
        }

        public boolean contains(double value) {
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
        ));
    }
}
