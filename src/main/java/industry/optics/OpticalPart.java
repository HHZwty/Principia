package industry.optics;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 一格光学构件。自身性质、端口方向与局部散射关系全部静态声明；
 * 光源档位、吸收热量、工艺剂量和采样保持值由 OpticalWorld 的运行时状态持有。
 */
public record OpticalPart(Kind kind, Facing face, Facing turn, double coefficient,
                          Spectrum response, Spectrum emission, double heatCapacityJPerK,
                          int samplePeriodTicks, OpticalCapability capability) {
    public enum Kind {
        SOURCE, MIRROR, SPLITTER, FILTER, SENSOR, ABSORBER, PROCESSOR
    }

    /** 局部散射边：从入射面 in 到出射面 out，逐频段乘以 factor。 */
    public record Link(Facing in, Facing out, Spectrum factor) {}

    public OpticalPart {
        Objects.requireNonNull(kind);
        if (response == null) response = Spectrum.ZERO;
        if (emission == null) emission = Spectrum.ZERO;
        if (!Double.isFinite(coefficient) || coefficient < 0) {
            throw new IllegalArgumentException("系数必须为非负有限数");
        }
        switch (kind) {
            case SOURCE -> {
                require(face != null && emission.total() > 0 && Double.isFinite(emission.total()) && turn == null
                                && coefficient == 0 && response.isZero() && heatCapacityJPerK == 0
                                && samplePeriodTicks == 0 && capability == null,
                        "光源需要出射面和额定光谱");
            }
            case MIRROR -> {
                require(face != null && turn != null && coefficient <= 1
                                && (face.axis() != turn.axis() || face == turn)
                                && emission.isZero() && response.isZero() && heatCapacityJPerK == 0
                                && samplePeriodTicks == 0 && capability == null,
                        "反射镜需要两个面，同轴时只能同面反射");
            }
            case SPLITTER -> {
                require(face != null && turn != null && turn.axis() != face.axis()
                                && coefficient <= 0.5 && emission.isZero() && response.isZero()
                                && heatCapacityJPerK == 0 && samplePeriodTicks == 0 && capability == null,
                        "分光器的转向面须与主光轴垂直，反射比不超过 0.5");
            }
            case FILTER -> {
                require(face != null && turn == null && coefficient == 0
                                && response.allAtMost(1) && emission.isZero() && heatCapacityJPerK == 0
                                && samplePeriodTicks == 0 && capability == null,
                        "滤光片需要光轴和逐频段透射系数");
            }
            case SENSOR -> {
                require(face != null && turn == null && coefficient == 0
                                && response.allAtMost(1) && emission.isZero() && heatCapacityJPerK == 0
                                && samplePeriodTicks >= 1 && capability == null,
                        "传感器需要光轴、耦合系数和采样周期");
            }
            case ABSORBER -> {
                require(face == null && turn == null && coefficient == 0 && response.isZero()
                                && emission.isZero() && heatCapacityJPerK > 0
                                && Double.isFinite(heatCapacityJPerK) && samplePeriodTicks == 0
                                && capability == null,
                        "吸收体需要正热容");
            }
            case PROCESSOR -> {
                require(face == null && turn == null && coefficient == 0 && response.isZero()
                                && emission.isZero() && heatCapacityJPerK == 0
                                && samplePeriodTicks == 0 && capability != null,
                        "工艺头需要能力声明");
            }
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    /** 额定光谱即满档发射光谱，单位为 W。档位由 OpticalWorld 命令设置。 */
    public static OpticalPart source(Facing output, Spectrum emission) {
        return new OpticalPart(Kind.SOURCE, output, null, 0, Spectrum.ZERO,
                Objects.requireNonNull(emission), 0, 0, null);
    }

    /** 两个面可以相同（原路返回），或互相垂直（转 90°）。 */
    public static OpticalPart mirror(Facing a, Facing b, double reflectivity) {
        return new OpticalPart(Kind.MIRROR, a, b, reflectivity, Spectrum.ZERO,
                Spectrum.ZERO, 0, 0, null);
    }

    /** entry 为光束进入的面，turn 为反射出去的面；透射从 entry 的反面直出。 */
    public static OpticalPart splitter(Facing entry, Facing turn, double reflectivity) {
        return new OpticalPart(Kind.SPLITTER, entry, turn, reflectivity, Spectrum.ZERO,
                Spectrum.ZERO, 0, 0, null);
    }

    /** face 与其反面构成直通轴，response 为逐频段透射系数，其余被吸收。 */
    public static OpticalPart filter(Facing face, Spectrum transmittance) {
        return new OpticalPart(Kind.FILTER, face, null, 0, transmittance,
                Spectrum.ZERO, 0, 0, null);
    }

    /** 直通式探头。response 为逐频段耦合/截走系数，其余继续透射；信号读数报告入射光本身。 */
    public static OpticalPart sensor(Facing face, Spectrum coupling, int periodTicks) {
        if (periodTicks < 1) throw new IllegalArgumentException("采样周期须为正");
        return new OpticalPart(Kind.SENSOR, face, null, 0, coupling,
                Spectrum.ZERO, 0, periodTicks, null);
    }

    /** 六个面全部吸收，吸收功率累积为热能。 */
    public static OpticalPart absorber(double heatCapacityJPerK) {
        return new OpticalPart(Kind.ABSORBER, null, null, 0, Spectrum.ZERO,
                Spectrum.ZERO, heatCapacityJPerK, 0, null);
    }

    /** 六个面全部吸收；达到能力功率门槛时累积工艺剂量。 */
    public static OpticalPart processor(OpticalCapability capability) {
        return new OpticalPart(Kind.PROCESSOR, null, null, 0, Spectrum.ZERO,
                Spectrum.ZERO, 0, 0, Objects.requireNonNull(capability));
    }

    /** 能被该构件接收的入射面。光源不接受入射。 */
    public Set<Facing> inputFaces() {
        return switch (kind) {
            case SOURCE -> Set.of();
            case MIRROR -> face == turn ? EnumSet.of(face) : EnumSet.of(face, turn);
            case SPLITTER -> EnumSet.of(face, face.opposite(), turn);
            case FILTER, SENSOR -> EnumSet.of(face, face.opposite());
            case ABSORBER, PROCESSOR -> EnumSet.allOf(Facing.class);
        };
    }

    /** 可能出射的面；光源只有发射面，吸收体和工艺头没有出射面。 */
    public Set<Facing> outputFaces() {
        return switch (kind) {
            case SOURCE -> EnumSet.of(face);
            case MIRROR -> face == turn ? EnumSet.of(face) : EnumSet.of(face, turn);
            case SPLITTER -> EnumSet.of(face, face.opposite(), turn);
            case FILTER, SENSOR -> EnumSet.of(face, face.opposite());
            case ABSORBER, PROCESSOR -> Set.of();
        };
    }

    public boolean acceptsInput(Facing incomingFace) {
        return inputFaces().contains(incomingFace);
    }

    public List<Link> links() {
        List<Link> list = new ArrayList<>();
        switch (kind) {
            case SOURCE, ABSORBER, PROCESSOR -> { }
            case MIRROR -> {
                Spectrum reflected = Spectrum.fill(coefficient);
                add(list, face, turn, reflected);
                if (face != turn) add(list, turn, face, reflected);
            }
            case SPLITTER -> {
                Facing straight = face.opposite();
                Spectrum reflected = Spectrum.fill(coefficient);
                Spectrum transmitted = Spectrum.fill(1 - coefficient);
                add(list, face, straight, transmitted);
                add(list, face, turn, reflected);
                add(list, straight, face, transmitted);
                add(list, straight, turn, reflected);
                add(list, turn, face, reflected);
                add(list, turn, straight, reflected);
            }
            case FILTER -> {
                add(list, face, face.opposite(), response);
                add(list, face.opposite(), face, response);
            }
            case SENSOR -> {
                Spectrum pass = Spectrum.ONE.remaining(response);
                add(list, face, face.opposite(), pass);
                add(list, face.opposite(), face, pass);
            }
        }
        return List.copyOf(list);
    }

    private static void add(List<Link> list, Facing in, Facing out, Spectrum factor) {
        if (!factor.isZero()) list.add(new Link(in, out, factor));
    }

    /** 入射面 in 处未被散射出去的逐频段系数，即该元件的吸收/截断损失。 */
    public Spectrum lossFactor(Facing in) {
        if (!acceptsInput(in)) throw new IllegalArgumentException("该面不接受入射");
        Spectrum used = Spectrum.ZERO;
        for (Link link : links()) {
            if (link.in() == in) used = used.plus(link.factor());
        }
        return Spectrum.ONE.remaining(used);
    }
}
