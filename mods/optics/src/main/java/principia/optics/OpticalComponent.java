package principia.optics;

import industry.optics.Facing;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.Locale;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.registries.DeferredBlock;

/** 光学方块种类与第一版可调档位的映射；核心仍只认识 OpticalPart。 */
enum OpticalComponent {
    SOURCE, MIRROR, SPLITTER, FILTER, LENS, SENSOR, ABSORBER, PROCESSOR;

    DeferredBlock<OpticalBlock> block;

    String id() {
        return "optical_" + name().toLowerCase(Locale.ROOT);
    }

    boolean usesTurn() {
        return this == MIRROR || this == SPLITTER;
    }

    boolean isSource() {
        return this == SOURCE;
    }

    int defaultSetting() {
        return switch (this) {
            case SOURCE, MIRROR, SPLITTER -> 2;
            case FILTER, SENSOR -> 0;
            default -> 1;
        };
    }

    double level(int setting) {
        return switch (setting) {
            case 0 -> 0;
            case 1 -> .5;
            default -> 1;
        };
    }

    String settingName(int setting) {
        int s = Math.clamp(setting, 0, 2);
        return switch (this) {
            case SOURCE -> "档位 " + (s * 50) + "%";
            case MIRROR -> "反射率 " + switch (s) { case 0 -> "0.5"; case 1 -> "0.8"; default -> "1.0"; };
            case SPLITTER -> "分光比 " + switch (s) { case 0 -> "0.1"; case 1 -> "0.25"; default -> "0.5"; };
            case FILTER -> "通带 " + switch (s) { case 0 -> "全通"; case 1 -> "可见+近红外"; default -> "中红外"; };
            case LENS -> "焦距 " + switch (s) { case 0 -> "0.5 m"; case 1 -> "1.0 m"; default -> "2.0 m"; };
            case SENSOR -> "耦合 " + switch (s) { case 0 -> "0（只读）"; case 1 -> "5%"; default -> "25%"; };
            case ABSORBER -> "热容 " + switch (s) { case 0 -> "100"; case 1 -> "1000"; default -> "10000"; } + " J/K";
            case PROCESSOR -> "能力 " + switch (s) { case 0 -> "cut-thin"; case 1 -> "cut-medium"; default -> "cut-heavy"; };
        };
    }

    static Facing facing(Direction direction) {
        return switch (direction) {
            case UP -> Facing.POS_Y;
            case DOWN -> Facing.NEG_Y;
            case NORTH -> Facing.NEG_Z;
            case SOUTH -> Facing.POS_Z;
            case WEST -> Facing.NEG_X;
            case EAST -> Facing.POS_X;
        };
    }

    /** 反射镜/分光器的转向面必须与主面垂直；方块状态异常时退回一个合法方向。 */
    static Direction turn(Direction facing, Direction turn) {
        if (turn.getAxis() != facing.getAxis()) return turn;
        return facing.getAxis().isVertical() ? Direction.NORTH : Direction.UP;
    }

    OpticalPart part(Direction facing, Direction turn, int setting) {
        int s = Math.clamp(setting, 0, 2);
        Facing main = facing(facing);
        return switch (this) {
            case SOURCE -> OpticalPart.source(main, Spectrum.of(0, 0, 0, 100));
            case MIRROR -> OpticalPart.mirror(main, facing(turn(facing, turn)),
                    switch (s) { case 0 -> .5; case 1 -> .8; default -> 1.0; });
            case SPLITTER -> OpticalPart.splitter(main, facing(turn(facing, turn)),
                    switch (s) { case 0 -> .1; case 1 -> .25; default -> .5; });
            case FILTER -> OpticalPart.filter(main, switch (s) {
                case 0 -> Spectrum.ONE;
                case 1 -> Spectrum.of(0, 1, 1, 0);
                default -> Spectrum.of(0, 0, 0, 1);
            });
            case LENS -> OpticalPart.lens(main, switch (s) { case 0 -> .5; case 1 -> 1.0; default -> 2.0; },
                    Spectrum.ONE);
            case SENSOR -> OpticalPart.sensor(main, switch (s) {
                case 0 -> Spectrum.ZERO;
                case 1 -> Spectrum.fill(.05);
                default -> Spectrum.fill(.25);
            }, 4);
            case ABSORBER -> OpticalPart.absorber(switch (s) {
                case 0 -> 100;
                case 1 -> 1000;
                default -> 10000;
            });
            case PROCESSOR -> OpticalPart.processor(new OpticalCapability(
                    switch (s) { case 0 -> "cut-thin"; case 1 -> "cut-medium"; default -> "cut-heavy"; },
                    switch (s) { case 0 -> 20; case 1 -> 50; default -> 80; },
                    switch (s) { case 0 -> 5; case 1 -> 20; default -> 80; }));
        };
    }
}
