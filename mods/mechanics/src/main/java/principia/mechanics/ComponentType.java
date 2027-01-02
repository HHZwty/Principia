package principia.mechanics;

import industry.foundation.Axis;
import industry.core.Part;
import java.util.Locale;
import net.neoforged.neoforge.registries.DeferredBlock;

enum ComponentType {
    MOTOR, FRAME, BEARING, SHAFT, GEAR_20, GEAR_40, GEAR_60, FLYWHEEL, ROLL, BELT, MECHANICAL_SHEAR,
    SHEAR_FEED, KNIFE_ROTOR, FINE_GEAR_30, FINE_GEAR_60,
    SMALL_PULLEY, PULLEY, LARGE_PULLEY, DRIVE_BELT, CVT, LOAD_BENCH, TOOTHED_ROLL;
    DeferredBlock<MachineBlock> block;
    String id() { return name().toLowerCase(Locale.ROOT); }
    boolean roll() { return this==ROLL || this==TOOTHED_ROLL; }
    static boolean isRoll(net.minecraft.world.level.block.state.BlockState state) {
        return state.getBlock() instanceof MachineBlock block && block.type.roll();
    }
    boolean pulley() { return this==SMALL_PULLEY || this==PULLEY || this==LARGE_PULLEY; }
    boolean cutter() { return this==MECHANICAL_SHEAR || this==SHEAR_FEED || this==KNIFE_ROTOR; }
    boolean horizontalFeed() { return this==BELT || this==MECHANICAL_SHEAR || this==SHEAR_FEED; }
    boolean moving() { return this != LOAD_BENCH && this != CVT && this != DRIVE_BELT && this != FRAME && this != MOTOR && this != BEARING; }
    Part part(Axis axis, int setting) {
        return switch (this) {
            case FRAME -> Part.frame();
            case LOAD_BENCH -> Part.loadBench(axis,setting==0 ? 0 : setting==1 ? 20000 : 60000);
            case MOTOR -> Part.motor(axis, 3, switch (setting) { case 1 -> 10000; case 2 -> 60000; default -> 40000; });
            case BEARING -> Part.bearing(axis);
            case SMALL_PULLEY, PULLEY, LARGE_PULLEY -> Part.pulley(axis==Axis.Y ? Axis.X : axis,
                    this==SMALL_PULLEY ? .125 : this==PULLEY ? .25 : .375,setting);
            case DRIVE_BELT -> Part.driveBelt(axis==Axis.Y ? Axis.X : axis);
            case CVT -> Part.cvt(axis,setting==0);
            case SHAFT -> Part.shaft(axis);
            case GEAR_20 -> Part.gear(axis, 20);
            case GEAR_40 -> Part.gear(axis, 40);
            case GEAR_60 -> Part.gear(axis, 60);
            case FINE_GEAR_30 -> Part.fineGear(axis,30);
            case FINE_GEAR_60 -> Part.fineGear(axis,60);
            case SHEAR_FEED -> Part.shearFeed(axis==Axis.Y ? Axis.X : axis);
            case KNIFE_ROTOR -> Part.knifeRotor(axis==Axis.Y ? Axis.X : axis);
            case FLYWHEEL -> Part.flywheel(axis, 1500);
            case MECHANICAL_SHEAR -> Part.shear(axis==Axis.Y ? Axis.X : axis);
            case BELT -> Part.belt(axis==Axis.Y ? Axis.X : axis,.25);
            case TOOTHED_ROLL -> Part.roll(axis,.49,true);
            case ROLL -> Part.roll(axis, .49, false);
        };
    }
}
