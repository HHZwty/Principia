package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import static industry.foundation.Axis.X;
import static industry.foundation.Axis.Z;

final class Scenes {
    private Scenes() {}
    static final Pos ROOT = new Pos(0, 0, 0);
    static final Lane ENTRY = new Lane(ROOT, Z);
    static final Workpiece STOCK = Workpiece.steel(.1, .025, 1, 1050);

    static Workshop mill() {
        Workshop w = new Workshop();
        rolls(w, ROOT, .49, 3, 40000, false);
        return w;
    }

    static void rolls(Workshop w, Pos root, double radius, double speed, double torque, boolean teeth) {
        for (int y = 0; y < 2; y++) {
            Pos p = root.offset(Axis.Y, y);
            w.place(p, Part.roll(X, radius, teeth));
            for (int x : new int[]{-1, 1}) {
                Pos support = p.offset(X, x);
                w.place(support, Part.bearing(X));
                w.place(support.offset(Z, -1), Part.frame());
            }
            w.place(p.offset(X, -2), Part.gear(X, 40));
        }
        w.place(root.offset(X, -3), Part.motor(X, speed, torque));
    }

    static void advance(Workshop w, int count) {
        for (int i = 0; i < count; i++) w.tick();
    }
}
