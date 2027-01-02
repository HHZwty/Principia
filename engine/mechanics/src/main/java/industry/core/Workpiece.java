package industry.core;

import java.util.Objects;

/**
 * 不可变的工件或一批散料。尺寸用 m，温度用 °C。
 * 矿石按单层颗粒平铺，厚度代表粒径，长度代表整批物料占用的等效带长。
 */
public record Workpiece(Material material, double width, double thickness,
                        double length, double temperatureC, boolean remnant) {
    public Workpiece(Material material,double width,double thickness,double length,double temperatureC) {
        this(material,width,thickness,length,temperatureC,false);
    }

    public enum Material {
        IRON(7870, false),
        STEEL(7850, false),
        ORE(2600, true);

        final double density; // kg/m³，散料采用堆积密度
        final boolean brittle;

        Material(double density, boolean brittle) {
            this.density = density;
            this.brittle = brittle;
        }
    }

    public Workpiece {
        Objects.requireNonNull(material, "material");
        double kg = width * thickness * length * material.density;
        if (!(width > 0 && thickness > 0 && length > 0 && kg > 0 && Double.isFinite(kg))) {
            throw new IllegalArgumentException("工件尺寸和质量必须为有限正数");
        }
        if (!Double.isFinite(temperatureC) || temperatureC < -273.15) {
            throw new IllegalArgumentException("无效的工件温度");
        }
    }

    public static Workpiece steel(double width, double thickness, double length, double temperatureC) {
        return new Workpiece(Material.STEEL, width, thickness, length, temperatureC);
    }

    public static Workpiece ore(double width, double thickness, double length) {
        return new Workpiece(Material.ORE, width, thickness, length, 20);
    }

    public double density() {
        return material.density;
    }

    public double mass() {
        return width * thickness * length * density();
    }

    /** 仅在标准物品交接边界量化，工厂内部仍使用连续尺寸。 */
    public long massMg() {
        double mg = mass() * 1_000_000;
        if (mg < 1 - 1e-10 || mg > (1L << 50))
            throw new IllegalArgumentException("mass outside supported item range");
        return Math.round(mg);
    }

    public record Cut(Workpiece head, Workpiece tail) {}

    /** 横向剪断一件连续材料，零切缝；设备另行判断刀具能力。 */
    public java.util.Optional<Cut> shear(double atM) {
        double rest = length - atM;
        if (material.brittle || !(atM > 0 && rest > 0 && rest < length)) return java.util.Optional.empty();
        return java.util.Optional.of(new Cut(
                new Workpiece(material, width, thickness, atM, temperatureC),
                new Workpiece(material, width, thickness, rest, temperatureC,true)));
    }

    public double particleSize() {
        return material.brittle ? thickness : 0;
    }

    /** 估算加工所需的平均压力（Pa）。原型只模拟固态，参数供游戏平衡调整。 */
    public double strength() {
        if (material.brittle) return 32e6;
        double hot = Math.max(0, Math.min(1, (temperatureC - 20) / 1030));
        return 250e6 - hot * 190e6;
    }

    /** 忽略宽展、热膨胀和损耗，厚度与长度成反比。 */
    Workpiece reducedTo(double newThickness) {
        return new Workpiece(material, width, newThickness,
                length * (thickness / newThickness), temperatureC,remnant);
    }
}
