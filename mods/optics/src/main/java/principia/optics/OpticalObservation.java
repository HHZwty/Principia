package principia.optics;

import principia.Observation;
import industry.foundation.Pos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import static principia.Goggles.Module.*;
import static principia.Observation.*;
import industry.optics.Facing;
import industry.optics.OpticalPart;
import industry.optics.OpticalWorld;
import industry.optics.Spectrum;
import static principia.optics.OpticalData.*;

final class OpticalObservation {
    private static String fmt(String pattern,Object... args) { return String.format(Locale.ROOT,pattern,args); }
    private static String bandSummary(Spectrum spectrum) {
        String[] names={"UV","可见","近红外","中红外"};
        StringBuilder builder=new StringBuilder();
        int count=0;
        for (int i=0;i<Spectrum.BANDS;i++) if (spectrum.band(i)>1e-9) {
            if (count++>0) builder.append('/');
            builder.append(names[i]);
        }
        if (count==0) return "无";
        return count==Spectrum.BANDS ? "全通" : builder.toString();
    }

    private static String facingShort(Facing facing) {
        if (facing==null) return "—";
        return switch (facing) {
            case POS_X -> "东";
            case NEG_X -> "西";
            case POS_Y -> "上";
            case NEG_Y -> "下";
            case POS_Z -> "南";
            case NEG_Z -> "北";
        };
    }

    /** 护目镜光学显示模块：只读当前方块在所在光路分段中的输入、输出与自身性质。 */
    static Observation opticalSample(ServerLevel level,BlockPos at,int mask) {
        if (!OPTICAL.in(mask)) return null;
        OpticalData data=OpticalData.of(level);
        data.sync(level,at,level.getBlockState(at));
        OpticalWorld world=data.lookup(at);
        if (world==null) return null;
        world.commit();
        Pos p=pos(at);
        OpticalPart part=world.part(p).orElse(null);
        var reading=world.read(p);
        if (part==null || reading.isEmpty()) return null;
        var r=reading.get();
        var rows=new ArrayList<Row>();
        OpticalWorld.Segment segment=world.segmentAt(p).orElse(null);
        boolean onBoundary=false;
        if (segment!=null) {
            for (var link : segment.links()) if (link.from().equals(p)
                    && world.isBreakpoint(link.from(),link.direction())) onBoundary=true;
            for (var boundary : segment.boundaries()) if (!boundary.outgoing()
                    && boundary.target().equals(p)) onBoundary=true;
        }
        String kind=OpticalData.kindName(part.kind());
        String state=OpticalData.stateName(r.state());
        rows.add(new Row(OPTICAL.color,kind+" · "+state+(onBoundary?" · 断点":""),
                kind+" "+state+(onBoundary?" 断点":""),5));
        rows.add(new Row(OPTICAL.color,fmt("入 %.2f W · 出 %.2f W · 吸 %.2f W · 光斑 %.3f m",
                r.incident().total(),r.outgoing().total(),r.absorbed().total(),r.spotRadiusM()),
                fmt("入%.2f 出%.2f 吸%.2f",r.incident().total(),r.outgoing().total(),r.absorbed().total()),4));
        String property;
        switch (part.kind()) {
            case SOURCE -> property=fmt("档位 %.0f%% · 发射 %s",world.sourceLevel(p)*100,bandSummary(part.emission()));
            case MIRROR -> property=fmt("反射 %.0f%% · %s→%s",part.coefficient()*100,
                    facingShort(part.face()),facingShort(part.turn()));
            case SPLITTER -> property=fmt("反射 %.0f%% / 透射 %.0f%% · 转向 %s",part.coefficient()*100,
                    (1-part.coefficient())*100,facingShort(part.turn()));
            case FILTER -> property="通带 "+bandSummary(part.response());
            case LENS -> property=fmt("焦距 %.2f m · 透射 %s",part.coefficient(),bandSummary(part.response()));
            case SENSOR -> property=fmt("耦合 %s · 每 %d 刻采样",bandSummary(part.response()),part.samplePeriodTicks());
            case ABSORBER -> property=fmt("热容 %.0f J/K",part.heatCapacityJPerK());
            case PROCESSOR -> property=fmt("能力 %s · 门槛 %.0f W / %.0f J",part.capability().name(),
                    part.capability().requiredPowerW(),part.capability().requiredDoseJ());
            default -> property="";
        }
        rows.add(new Row(OPTICAL.color,property,property,3));
        switch (part.kind()) {
            case ABSORBER -> rows.add(new Row(OPTICAL.color,fmt("储热 %.1f J · %.2f °C",
                    r.storedJ(),world.temperatureC(p)),"",2));
            case PROCESSOR -> rows.add(new Row(OPTICAL.color,fmt("剂量 %.1f / %.1f J · %s",
                    r.storedJ(),part.capability().requiredDoseJ(),r.ready()?"能力就绪":"剂量累积中"),"",2));
            case SENSOR -> rows.add(new Row(OPTICAL.color,r.sample()
                    .map(sample -> fmt("信号 %.2f W @ 第 %d 刻",sample.measured().total(),sample.tick()))
                    .orElse("等待下一次采样"),"",2));
            default -> { }
        }
        if (segment!=null) {
            String flow=fmt("界入 %.2f W · 界出 %.2f W",segment.balance().inflow().total(),
                    segment.balance().outflow().total());
            rows.add(new Row(OPTICAL.color,fmt("分段 %d 件 · %s",segment.members().size(),flow),
                    onBoundary?flow:"",onBoundary?4:1));
            for (var link : segment.links()) {
                if (!link.from().equals(p) || !world.isBreakpoint(link.from(),link.direction())) continue;
                String target=link.hit().map(hit -> block(hit).toShortString()).orElse("逸出");
                rows.add(new Row(OPTICAL.color,fmt("断点出 %s → %s · %.2f W",
                        facingShort(link.direction()),target,link.flux().total()),"",2));
            }
            for (var boundary : segment.boundaries()) {
                if (boundary.outgoing() || !boundary.target().equals(p)) continue;
                rows.add(new Row(OPTICAL.color,fmt("断点入 %s · %s → %s · %.2f W",
                        facingShort(boundary.direction()),block(boundary.from()).toShortString(),
                        block(boundary.target()).toShortString(),boundary.flux().total()),"",2));
            }
        }
        return new Observation(level.dimension().location(),at,mask,List.copyOf(rows),null,null);
    }

}
