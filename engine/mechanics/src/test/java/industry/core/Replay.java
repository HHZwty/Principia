package industry.core;

import industry.foundation.Pos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static industry.core.Scenes.*;

/** 每行是一次 tick 的结束状态，load_N 是本步求解前的需求分离力。 */
public final class Replay {
    private Replay() {}

    private static String location(Lane lane) {
        Pos p = lane.pos();
        return p.x() + ":" + p.y() + ":" + p.z() + "/" + lane.axis();
    }

    static String trace(boolean stalled) {
        Workshop w = new Workshop();
        rolls(w, ROOT, .49, 3, stalled ? 10000 : 40000, false);
        w.commit();
        StringBuilder csv = new StringBuilder(
                "tick,action,omega_rad_s,load_N,lane,state,progress,mass_kg,thickness_m,length_m,item_id\n");
        for (int tick = 1; tick <= 100; tick++) {
            boolean feed = tick == (stalled ? 1 : 31);
            if (feed && !w.feed(ENTRY, 1, STOCK)) throw new IllegalStateException("feed");
            var before = w.read(ENTRY).orElseThrow();
            w.tick();
            var after = w.read(ENTRY).orElseThrow();
            var out = w.drainOutputs();
            if (out.size() > 1) throw new IllegalStateException("duplicate output");
            var exit = out.isEmpty() ? null : out.get(0);
            Workpiece p = exit == null ? after.piece().orElse(null) : exit.piece();
            csv.append(tick).append(',').append(feed ? "feed" : "").append(',')
                    .append(w.speed(ROOT)).append(',').append(before.requiredForce()).append(',')
                    .append(p == null ? "" : location(exit == null ? ENTRY : exit.location())).append(',')
                    .append(exit == null ? after.state().name() : exit.reason().name()).append(',')
                    .append(exit == null ? after.progress() : 1.0).append(',')
                    .append(p == null ? ",," : p.mass() + "," + p.thickness() + "," + p.length())
                    .append(',').append(exit == null ? "" : exit.itemId().orElse("ungraded")).append('\n');
        }
        return csv.toString();
    }

    public static void main(String[] args) throws IOException {
        for (boolean stalled : new boolean[]{false, true}) {
            Path path = Path.of("build", stalled ? "stall.csv" : "rolling.csv");
            Files.writeString(path, trace(stalled));
            System.out.println(path);
        }
    }
}
