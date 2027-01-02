package industry.core;

import industry.foundation.Axis;
import industry.foundation.Port;
import industry.foundation.IndustrialModule;

import java.util.Objects;

/**
 * 一格部件。axis 指向旋转轴正向，角速度遵循右手定则。
 * 单位依次为 kg·m²、N·m·s/rad、齿数、m、rad/s、N·m。工厂方法里的数值是游戏初值。
 */
public record Part(Kind kind, Axis axis, double inertia, double drag, int teeth,
                   double radius, double targetSpeed, double maxTorque, int beltLinks, Cvt cvt) implements IndustrialModule {
    public Part(Kind kind, Axis axis, double inertia, double drag, int teeth,
                double radius, double targetSpeed, double maxTorque, int beltLinks) {
        this(kind,axis,inertia,drag,teeth,radius,targetSpeed,maxTorque,beltLinks,null);
    }

    /** Constant resisting torque in N·m. The solver always opposes motion, including backdrive. */
    public static Part loadBench(Axis axis,double torque) {
        return new Part(Kind.LOAD_BENCH,axis,15,.2,0,0,0,torque);
    }

    public static Part cvt(Axis axis, boolean positiveOutput) {
        return new Part(Kind.CVT,axis,8,.3,0,0,0,0,0,new Cvt(positiveOutput,1,1,false));
    }
    Part withCvt(Cvt value) {
        return new Part(kind,axis,inertia,drag,teeth,radius,targetSpeed,maxTorque,beltLinks,value);
    }

    /** Pulleys expose a belt port only where a strap was fastened. */
    public static final int NEGATIVE = 1, POSITIVE = 2, BOTH = NEGATIVE | POSITIVE;

    public Part(Kind kind, Axis axis, double inertia, double drag, int teeth,
                double radius, double targetSpeed, double maxTorque) {
        this(kind,axis,inertia,drag,teeth,radius,targetSpeed,maxTorque,0);
    }

    private static final Port.Signal SPEED = new Port.Signal(
            Port.Quantity.ANGULAR_SPEED, Port.Direction.OUT, 0);
    private static final Port.Rotation[] AXLES = {
            new Port.Rotation(Axis.X, Port.Geometry.AXLE, 0),
            new Port.Rotation(Axis.Y, Port.Geometry.AXLE, 0),
            new Port.Rotation(Axis.Z, Port.Geometry.AXLE, 0)
    };

    @Override
    public Port port(Axis normal, int side, Port.Domain domain) {
        if (kind == Kind.FRAME) return null;
        if (kind == Kind.DRIVE_BELT && normal == axis) return null;
        if (domain == Port.Domain.SIGNAL) return normal == axis ? SPEED : null;
        if (domain != Port.Domain.ROTATION) return null;
        if (normal == axis && cvt!=null && (side>0)==cvt.positiveOutput())
            return new Port.Rotation(axis,Port.Geometry.AXLE,0,cvt.ratio());
        if (normal == axis) return AXLES[axis.ordinal()];
        if (kind == Kind.FINE_GEAR) return new Port.Rotation(axis, Port.Geometry.FINE_PITCH, teeth);
        if (kind == Kind.GEAR) return new Port.Rotation(axis, Port.Geometry.PITCH_CONTACT, teeth);
        if (normal != Axis.Y && (kind == Kind.DRIVE_BELT ||
                (beltLinks & (side < 0 ? NEGATIVE : POSITIVE)) != 0))
            return new Port.Rotation(axis, Port.Geometry.DRIVE_BELT, radius);
        if (kind == Kind.BELT && normal != Axis.Y)
            return new Port.Rotation(axis, Port.Geometry.BELT_SURFACE, radius);
        return null;
    }

    public Part {
        Objects.requireNonNull(kind);
        if ((kind==Kind.CVT)!=(cvt!=null)) throw new IllegalArgumentException("Missing or unexpected CVT");
        Objects.requireNonNull(axis);
        if (!Double.isFinite(inertia) || !Double.isFinite(drag) || drag < 0
                || (kind == Kind.FRAME ? inertia != 0 : inertia <= 0)) {
            throw new IllegalArgumentException("活动部件需要正惯量，阻尼不得为负");
        }
        if (!Double.isFinite(targetSpeed) || !Double.isFinite(maxTorque) || maxTorque < 0
                || (kind != Kind.MOTOR && (kind != Kind.LOAD_BENCH && maxTorque != 0 || targetSpeed != 0))) {
            throw new IllegalArgumentException("无效的驱动参数");
        }
        boolean validTeeth = switch (kind) {
            case FINE_GEAR -> teeth == 30 || teeth == 60;
            case GEAR -> teeth >= 1 && teeth < 80;
            default -> teeth == 0;
        };
        if (!validTeeth) {
            throw new IllegalArgumentException("普通齿轮为 1~79 齿，细齿轮为 30 或 60 齿");
        }
        if (beltLinks < 0 || beltLinks > BOTH || (kind != Kind.PULLEY && beltLinks != 0))
            throw new IllegalArgumentException("Invalid pulley connections");
        boolean horizontal = kind == Kind.PULLEY || kind == Kind.DRIVE_BELT
                || kind == Kind.BELT || kind == Kind.SHEAR || kind == Kind.SHEAR_FEED || kind == Kind.KNIFE_ROTOR;
        if (horizontal && axis == Axis.Y) {
            throw new IllegalArgumentException("带传动、输送带和剪板机要求水平轴");
        }
        boolean surface = kind == Kind.SMOOTH_ROLL || kind == Kind.TOOTHED_ROLL || horizontal;
        if (surface ? !(radius > 0 && radius <= 0.5) : radius != 0) {
            throw new IllegalArgumentException("辊或带轮半径须在 (0, 0.5] m 内，其余部件填 0");
        }
    }

    /** Prototype continuous rim ratings in m/s (not fracture predictions). Divide by
     * working radius to obtain rad/s. A gear's pitch radius is teeth / (meshing pair tooth sum) metres. */
    public double ratedOmega() {
        return switch (kind) {
            case FRAME -> Double.POSITIVE_INFINITY;
            case GEAR -> 30.0 / (teeth/80.0);
            case FINE_GEAR -> 30.0 / (teeth/90.0);
            case KNIFE_ROTOR -> 10.0 / radius;
            case FLYWHEEL -> 10.0 / .45; // cast rim
            case BELT, PULLEY, DRIVE_BELT -> 6.0 / radius;   // flexible belt
            case SHEAR, SHEAR_FEED -> 2.0 / radius;  // feed rolls
            case SMOOTH_ROLL, TOOTHED_ROLL -> 30.0 / radius;
            case CVT -> 240 / Math.max(1,cvt.ratio());
            case LOAD_BENCH, MOTOR, SHAFT, BEARING -> 30.0 / .125;
        };
    }

    public boolean isRoll() {
        return kind == Kind.SMOOTH_ROLL || kind == Kind.TOOTHED_ROLL;
    }

    /** 无需电网的实验动力源。负速度反转，零扭矩断开动力。 */
    public static Part motor(Axis axis, double targetSpeed, double maxTorque) {
        return new Part(Kind.MOTOR, axis, 25, 0.2, 0, 0, targetSpeed, maxTorque);
    }

    public static Part pulley(Axis axis, double radius, int links) {
        return new Part(Kind.PULLEY,axis,64*radius*radius,.06,0,radius,0,0,links);
    }

    /** One metre of belt, referenced to a virtual 250 mm radius. The radius cancels
     * between consecutive ratios; there is no physical axle or material station here. */
    public static Part driveBelt(Axis axis) {
        return new Part(Kind.DRIVE_BELT,axis,.125,.005,0,.25,0,0);
    }

    public static Part shaft(Axis axis) {
        return new Part(Kind.SHAFT, axis, 2, 0.05, 0, 0, 0, 0);
    }

    public static Part bearing(Axis axis) {
        return new Part(Kind.BEARING, axis, 1, 0.02, 0, 0, 0, 0);
    }

    public static Part frame() {
        return new Part(Kind.FRAME, Axis.Y, 0, 0, 0, 0, 0, 0);
    }

    public static Part flywheel(Axis axis, double inertia) {
        return new Part(Kind.FLYWHEEL, axis, inertia, 0.1, 0, 0, 0, 0);
    }

    public static Part gear(Axis axis, int teeth) {
        return new Part(Kind.GEAR, axis, 0.02 * teeth * teeth, 0.1, teeth, 0, 0, 0);
    }

    public static Part fineGear(Axis axis, int teeth) {
        double pitch = teeth / 90.0;
        return new Part(Kind.FINE_GEAR, axis, 128 * pitch * pitch, .1, teeth, 0, 0, 0);
    }

    public static Part shearFeed(Axis axis) {
        return new Part(Kind.SHEAR_FEED, axis, 4, .1, 0, .5 / (2*Math.PI), 0, 0);
    }

    public static Part knifeRotor(Axis axis) {
        return new Part(Kind.KNIFE_ROTOR, axis, 12, .2, 0, .49, 0, 0);
    }

    /** 以一米长实心钢圆柱估算各段惯量。 */
    public static Part roll(Axis axis, double radius, boolean toothed) {
        double inertia = 0.5 * 7850 * Math.PI * Math.pow(radius, 4);
        return new Part(toothed ? Kind.TOOTHED_ROLL : Kind.SMOOTH_ROLL,
                axis, inertia, 0.5, 0, radius, 0, 0);
    }

    /** 独立驱动的剪板机。送料辊只通过轴端取力，不把相邻输送带当作传动轴。 */
    public static Part shear(Axis axis) {
        return new Part(Kind.SHEAR, axis, 12, 0.2, 0, .25, 0, 0);
    }

    public static Part belt(Axis axis, double radius) {
        return new Part(Kind.BELT, axis, 1, 0.1, 0, radius, 0, 0);
    }
}
