package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 只在拓扑变化时扫描。几何接触与传动连接相互独立。 */
final class Geometry {
    private Geometry() {}

    static List<Nip> detect(Map<Pos, Part> parts) {
        Map<Pos, RollAssembly> rolls = indexRolls(parts);
        List<Nip> contacts = new ArrayList<>();
        rolls.forEach((pos, a) -> {
            for (Axis normal : Axis.values()) {
                if (normal == a.axis()) continue;
                RollAssembly b = rolls.get(pos.offset(normal, 1));
                if (b == null || b.axis() != a.axis()) continue;

                // 只查正向邻居，只在重叠区的第一个方块创建接触，错位长辊也只生成一次。
                int first = Math.max(a.first(), b.first());
                if (pos.coordinate(a.axis()) != first) continue;
                int end = Math.min(a.endExclusive(), b.endExclusive());
                contacts.add(new Nip(a, b, normal, first, end - first));
            }
        });
        contacts.sort(Comparator.comparing((Nip nip) -> nip.a().start())
                .thenComparing(nip -> nip.b().start()));
        return List.copyOf(contacts);
    }

    private static Map<Pos, RollAssembly> indexRolls(Map<Pos, Part> parts) {
        Map<Pos, RollAssembly> rolls = new HashMap<>();
        parts.forEach((start, part) -> {
            if (!part.isRoll()) return;
            Axis axis = part.axis();
            Pos before = start.offset(axis, -1);
            if (part.equals(parts.get(before))) return;

            int length = 1;
            while (part.equals(parts.get(start.offset(axis, length)))) length++;
            boolean supported = hasSupport(parts, before, axis)
                    && hasSupport(parts, start.offset(axis, length), axis);
            RollAssembly roll = new RollAssembly(start, axis, length, part.radius(),
                    part.kind() == Kind.TOOTHED_ROLL, supported);
            for (int i = 0; i < length; i++) rolls.put(start.offset(axis, i), roll);
        });
        return rolls;
    }

    static boolean hasSupport(Map<Pos, Part> parts, Pos pos, Axis axis) {
        Part bearing = parts.get(pos);
        if (bearing == null || bearing.kind() != Kind.BEARING || bearing.axis() != axis) return false;
        if (directFrame(parts,pos,axis)) return true;
        // The centre bearing of a cross has no free face. A complete cage of four
        // independently framed bearings can brace it. Never recurse through a chain.
        for (Axis side:Axis.values()) if (side!=axis) for (int sign:new int[]{-1,1}) {
            Pos q=pos.offset(side,sign);
            Part other=parts.get(q);
            if (other==null || other.kind()!=Kind.BEARING || other.axis()!=axis || !directFrame(parts,q,axis)) return false;
        }
        return true;
    }

    private static boolean directFrame(Map<Pos,Part> parts,Pos pos,Axis axis) {
        for (Axis side : Axis.values()) {
            if (side == axis) continue;
            if (isFrame(parts.get(pos.offset(side, 1))) || isFrame(parts.get(pos.offset(side, -1)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFrame(Part part) {
        return part != null && part.kind() == Kind.FRAME;
    }
}
