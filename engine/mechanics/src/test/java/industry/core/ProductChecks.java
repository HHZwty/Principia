package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import static industry.core.Scenes.*;
import static industry.core.Workpiece.Material.IRON;
import static industry.core.Workshop.*;
import java.util.List;

final class ProductChecks {
    private static final String INGOT = "minecraft:iron_ingot";
    private static final String THICK = "principia:thick_iron_plate";
    private static final String PLATE = "principia:iron_plate";
    private static final String THIN = "principia:thin_iron_plate";
    private static final String FOIL = "principia:iron_foil";
    private static final String ULTRA = "principia:ultrathin_iron_foil";

    private ProductChecks() {}

    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static Workshop millAt(double gap) {
        Workshop w = new Workshop();
        rolls(w, ROOT, (1-gap)/2, 3, 300000, false);
        return w;
    }

    private static Output await(Workshop w) {
        int previous = w.pendingOutputs().size();
        for (int tick = 0; tick < 500; tick++) {
            w.tick();
            var pending = w.pendingOutputs();
            if (pending.size() > previous) return pending.get(previous);
        }
        throw new AssertionError(w.read(ENTRY).toString());
    }

    private static Products pass(Workshop w, Products input, double gap, String target, long expectedCount) {
        check(w.setGapM(ENTRY,gap),"gap refused");
        check(w.gapM(ENTRY).orElseThrow()==gap,"gap readback");
        long total = 0;
        for (int i=0; i<input.count(); i++) {
            check(w.feedOne(ENTRY,1,input.itemId()),"refused item");
            check(!w.setGapM(ENTRY,.001),"changed gap during processing");
            check(!w.feedOne(ENTRY,1,input.itemId()),"double feed");
            Output output = await(w);
            check(output.itemId().orElseThrow().equals(target),"unexpected grade: "+output);
            check(w.collect(output,0).isEmpty(),"accepted without capacity");
            Receipt result = w.collect(output,64).orElseThrow();
            check(result.residueMg()==0,"unexpected remainder");
            Products items = result.products().orElseThrow();
            check(items.itemId().equals(target),"wrong item");
            total += items.count();
            check(w.collect(output,64).isEmpty() && w.reclaim(output).isEmpty(),"second claim");
        }
        check(total==expectedCount, target+" count="+total);
        System.out.println(input.itemId()+" x"+input.count()+" -> "+target+" x"+total);
        return new Products(target,total);
    }

    private static Workpiece iron(long mg, double thickness) {
        return new ProductCatalog.Standard(IRON,mg,.04,thickness).one();
    }

    private static void edges() {
        var c = ProductCatalog.defaults();
        double[] boundaries = {.00005,.0005,.003,.010,.030};
        String[] low = {ULTRA,FOIL,THIN,PLATE,THICK};
        String[] high = {FOIL,THIN,PLATE,THICK,"none"};
        for (int i=0; i<boundaries.length; i++) {
            double h = boundaries[i];
            check(c.classify(iron(500000,Math.nextDown(h))).orElseThrow().equals(low[i]),"lower "+h);
            check(c.classify(iron(500000,h)).orElse("none").equals(high[i]),"upper "+h);
        }
        c.standards().forEach((id,unit) -> {
            check(unit.one().massMg()==unit.unitMg(),id);
            if (!id.equals(INGOT)) check(c.classify(unit.one()).orElseThrow().equals(id),id);
        });
    }

    private static void ledger() {
        Workshop w = millAt(.005);
        for (int i=0;i<2;i++) {
            check(w.feed(ENTRY,1,iron(750000,.006)),"partial feed");
            await(w);
        }
        List<Output> pending = w.pendingOutputs();
        Output a = pending.get(0), b = pending.get(1);
        check(a != b && a.equals(b),"identical output setup");
        var first = w.collect(a,1).orElseThrow();
        check(first.products().orElseThrow().count()==1 && first.residueMg()==250000,"first split");
        check(w.collect(a,2).isEmpty(),"stale handle took identical batch");
        check(w.collect(b,1).isEmpty(),"partial receive");
        check(w.residueMg(b.location(),PLATE)==250000,"changed on refusal");
        check(w.residueMg(b.location(),FOIL)==0 && w.residueMg(ENTRY,PLATE)==0,"cross-bin leak");
        var second = w.collect(b,2).orElseThrow();
        check(second.products().orElseThrow().count()==2 && second.residueMg()==0,"second split");
        check(w.feed(ENTRY,1,iron(100000,.006)),"small feed");
        var small = w.collect(await(w),0).orElseThrow();
        check(small.products().isEmpty() && small.residueMg()==100000,"phantom item");
    }

    private static void rework() {
        Workshop close = millAt(.0199);
        check(close.feed(ENTRY,1,STOCK),"feed 19.9");
        Output near = await(close);
        check(near.itemId().isPresent() && close.collect(near,64).isEmpty(),"19.9 mm became a 20 mm item");
        check(close.reclaim(near).orElseThrow().massMg()==STOCK.massMg(),"near-standard plate lost");
        Workshop w = millAt(.0208);
        check(!w.feedOne(ENTRY,1,"unknown:item"),"unknown item");
        check(w.feed(ENTRY,1,STOCK),"steel feed");
        Output out = await(w);
        check(w.collect(out,64).isEmpty(),"ungraded standard");
        Workpiece raw = w.reclaim(out).orElseThrow();
        check(raw.thickness()==.0208 && raw.massMg()==STOCK.massMg(),"lost rework");
        check(w.reclaim(out).isEmpty(),"duplicated rework");
        Workshop finishing = mill();
        check(finishing.feed(ENTRY,1,raw),"finish");
        var batch = finishing.collect(await(finishing),1).orElseThrow().products().orElseThrow();
        check(batch.equals(new Products("industry:steel_plate_20mm",1)),"steel grade");
    }

    static void run() {
        edges();
        Workshop w = millAt(.020);
        check(w.setGapM(ENTRY,.00025) && w.feedOne(ENTRY,1,INGOT),"foil attempt");
        advance(w,10);
        check(w.read(ENTRY).orElseThrow().state()==State.NO_GRIP,"excessive draft must reject");
        check(w.extract(ENTRY).orElseThrow().massMg()==1_000_000 && w.pendingOutputs().isEmpty(),
                "rejected ingot must remain intact");
        check(!w.setGapM(ENTRY,.021) && !w.setGapM(ENTRY,Double.NaN)
                && !w.setGapM(ENTRY,0),"invalid gap");
        Products plates = pass(w,new Products(INGOT,1),.0095,PLATE,2);
        List<Nip> original = w.nips();
        Pos remote = new Pos(32,0,0);
        w.place(remote, Part.frame());
        w.commit();
        check(w.nips()==original && w.lastTouchedPositions()==0,"isolated placement recompiled");
        w.remove(remote);
        w.commit();
        check(w.nips()==original && w.lastTouchedPositions()==0,"isolated removal recompiled");
        w.place(new Pos(16,0,0),Part.shaft(Axis.X));
        w.commit();
        check(w.nips()==original && w.lastTouchedPositions()==1,"isolated shaft update");
        check(w.gapM(ENTRY).orElseThrow()==.0095,"lost gap on rebuild");
        Products thin = pass(w,plates,.002,THIN,4);
        pass(w,thin,.00025,FOIL,20);
        pass(w,plates,.00025,FOIL,20); // 独立对照：标准铁板能直接轧箔，无需强制中间工序。
        ledger();
        rework();
        System.out.println("PASS standardized products, tolerances, receipts, mass ledger and rework");
    }
}
