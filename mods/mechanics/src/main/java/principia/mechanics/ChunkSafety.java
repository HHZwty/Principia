package principia.mechanics;

import industry.foundation.Axis;
import industry.foundation.Pos;
import industry.foundation.Port;
import industry.foundation.Connection;

import industry.core.*;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import static principia.mechanics.FactoryData.*;

/** Read only committed workshop data and resident chunks. No tickets or cross-solver transfers. */
final class ChunkSafety {
    private ChunkSafety() {}

    static boolean edge(Pos p) {
        int x=p.x()&15, z=p.z()&15;
        return x==0 || x==15 || z==0 || z==15;
    }

    static boolean resident(ServerLevel level,Pos p) {
        return level.getChunkSource().getChunkNow(p.x()>>4,p.z()>>4)!=null;
    }

    static String reason(ServerLevel level,Pos cause) {
        return (resident(level,cause) ? "跨区块连接暂停 · 请移到同一区块" : "邻区块未加载 · 保留工件")
                +" ["+(cause.x()>>4)+", "+(cause.z()>>4)+"]";
    }

    static void refresh(ServerLevel level,FactoryData data,Workshop w,java.util.List<Pos> edges) {
        if (edges.isEmpty()) {
            w.setInterlocks(Map.of());
            return;
        }
        Map<Pos,Pos> stops=new HashMap<>();
        for (Pos p:edges) {
            Part part=w.partsView().get(p);
            int x=p.x()&15,z=p.z()&15;
            if (x==0 || x==15) check(data,p,part,p.offset(Axis.X,x==0?-1:1),Axis.X,stops);
            if (z==0 || z==15) check(data,p,part,p.offset(Axis.Z,z==0?-1:1),Axis.Z,stops);
        }
        // An unloaded destination is not air. Pause in-flight material before the next advance.
        for (Lane lane:w.lanes()) {
            int sign=w.batchDirection(lane);
            if (sign==0 || w.receiver(lane,sign)!=null) continue;
            Pos out=w.port(lane,sign).pos();
            if (!sameChunk(lane.pos(),out) && !resident(level,out)) stops.put(lane.pos(),out);
        }
        w.setInterlocks(stops);
    }

    static boolean sameChunk(Pos a,Pos b) {
        return (a.x()>>4)==(b.x()>>4) && (a.z()>>4)==(b.z()>>4);
    }

    private static boolean material(Part p,Axis normal) {
        return p.axis()!=normal && (p.kind()==Kind.BELT || p.kind()==Kind.SHEAR || p.kind()==Kind.SHEAR_FEED);
    }

    private static void check(FactoryData data,Pos p,Part part,Pos q,Axis normal,Map<Pos,Pos> stops) {
        Workshop neighbour=data.lookup(block(q));
        if (neighbour==null) return;
        Part other=neighbour.partsView().get(q);
        if (other==null) return;
        boolean rollPair=part.isRoll() && other.isRoll() && part.axis()==other.axis();
        if (rollPair || material(part,normal) && material(other,normal)
                || Connection.between(p,part,q,other,Port.Domain.ROTATION).isPresent()) stops.putIfAbsent(p,q);
    }
}
