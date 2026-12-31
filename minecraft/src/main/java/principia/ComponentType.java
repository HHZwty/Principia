package principia;

import industry.core.Axis;
import industry.core.Part;
import java.util.Locale;
import net.neoforged.neoforge.registries.DeferredBlock;

enum ComponentType {
    MOTOR, FRAME, BEARING, SHAFT, GEAR_20, GEAR_40, GEAR_60, FLYWHEEL, ROLL, BELT, MECHANICAL_SHEAR;
    DeferredBlock<MachineBlock> block;
    String id() { return name().toLowerCase(Locale.ROOT); }
    boolean horizontalFeed() { return this==BELT || this==MECHANICAL_SHEAR; }
    boolean moving() { return this != FRAME && this != MOTOR && this != BEARING; }
    Part part(Axis axis, int setting) {
        return switch (this) {
            case FRAME -> Part.frame();
            case MOTOR -> Part.motor(axis, 3, switch (setting) { case 1 -> 10000; case 2 -> 60000; default -> 40000; });
            case BEARING -> Part.bearing(axis);
            case SHAFT -> Part.shaft(axis);
            case GEAR_20 -> Part.gear(axis, 20);
            case GEAR_40 -> Part.gear(axis, 40);
            case GEAR_60 -> Part.gear(axis, 60);
            case FLYWHEEL -> Part.flywheel(axis, 1500);
            case MECHANICAL_SHEAR -> Part.shear(axis==Axis.Y ? Axis.X : axis);
            case BELT -> Part.belt(axis==Axis.Y ? Axis.X : axis,.25);
            case ROLL -> Part.roll(axis, .49, false);
        };
    }
}
