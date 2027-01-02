package principia.mechanics;

import industry.core.Workpiece;
import java.util.Locale;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Hot strip: 100 mm wide, 1050 °C. gauge = thickness in tenths of a mm.
 * units = gauge × length in mm, conserved exactly even for a recurring length.
 * Every reachable item is at most one billet; no reconstruction from display text. */
record Steel(int gauge, int units, boolean remnant) {
    Steel(int gauge,int units) { this(gauge,units,false); }
    static final int MIN=1, MAX=200, BILLET=250, FULL=250000, STANDARD=500;
    static final Steel BLANK=new Steel(BILLET,FULL);
    private static final String TAG="principia:workpiece";
    private static boolean valid(int g,int u) {
        return g==BILLET && u==FULL || g>=MIN && g<=MAX && u>0 && u<=FULL;
    }
    Steel {
        if (!valid(gauge,units)) throw new IllegalArgumentException("Invalid steel stock");
    }
    static int gauge(Workpiece piece) { return (int)Math.round(piece.thickness()*10000); }
    static String mm(int g) { return (g/10)+"."+(g%10); }
    double lengthMm() { return units/(double)gauge; }
    Workpiece piece() { return new Workpiece(Workpiece.Material.STEEL,.1,gauge/10000.0,lengthMm()/1000,1050,remnant); }
    static Steel from(Workpiece p) {
        int g=gauge(p);
        double exact=p.length()*1000*g;
        int u=(int)Math.round(exact);
        if (!valid(g,u) || p.material()!=Workpiece.Material.STEEL || p.temperatureC()!=1050 || p.width()!=.1
                || Math.abs(p.thickness()-g/10000.0)>1e-12 || Math.abs(exact-u)>1e-7) return null;
        return new Steel(g,u,p.remnant());
    }
    static int gauge(ItemStack stack) {
        Steel s=read(stack);
        return s==null ? 0 : s.gauge;
    }
    static Steel read(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.is(Mechanics.BILLET.get())) return BLANK;
        // alpha.3 fixed IDs always mean the entire rolled billet, not a 500 mm cut.
        if (stack.is(Mechanics.PLATE.get())) return new Steel(200,FULL);
        if (stack.is(Mechanics.THIN.get())) return new Steel(100,FULL);
        if (stack.is(Mechanics.CUT10.get())) return new Steel(100,100*STANDARD);
        if (stack.is(Mechanics.CUT20.get())) return new Steel(200,200*STANDARD);
        if (!stack.is(Mechanics.CUSTOM.get()) && !stack.is(Mechanics.LONG.get()) && !stack.is(Mechanics.WORKPIECE.get())) return null;
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        if (stack.is(Mechanics.CUSTOM.get())) {
            int old=data.getInt("principia_gauge");
            return old>=MIN && old<=MAX && old!=100 && old!=200 ? new Steel(old,FULL) : null;
        }
        var tag=data.getCompound(TAG);
        if (tag.getInt("version")!=1 || !"steel".equals(tag.getString("material")) || !"plate".equals(tag.getString("shape"))
                || tag.getInt("width_mm")!=100 || tag.getInt("temp_c")!=1050) return null;
        int g=tag.getInt("gauge"), u=tag.getInt("units");
        if (!valid(g,u)) return null;
        Steel s=new Steel(g,u,tag.getBoolean("remnant"));
        return stack.is(s.item()) ? s : null;
    }
    private boolean standardSection() { return gauge==100 || gauge==200; }
    private Item item() {
        if (gauge==BILLET) return Mechanics.BILLET.get();
        if (!standardSection() || units<STANDARD*gauge) return Mechanics.WORKPIECE.get();
        if (units==STANDARD*gauge) return (gauge==100 ? Mechanics.CUT10 : Mechanics.CUT20).get();
        if (units==FULL) return (gauge==100 ? Mechanics.THIN : Mechanics.PLATE).get();
        return Mechanics.LONG.get();
    }
    static ItemStack stack(Workpiece p) {
        Steel s=from(p);
        return s==null ? ItemStack.EMPTY : s.stack();
    }
    ItemStack stack() {
        ItemStack result=new ItemStack(item());
        if (result.is(Mechanics.LONG.get()) || result.is(Mechanics.WORKPIECE.get())) {
            var tag=new net.minecraft.nbt.CompoundTag();
            tag.putInt("version",1); tag.putString("material","steel"); tag.putString("shape","plate");
            tag.putInt("width_mm",100); tag.putInt("temp_c",1050);
            tag.putInt("gauge",gauge); tag.putInt("units",units);
            if (remnant) tag.putBoolean("remnant",true);
            CustomData.update(DataComponents.CUSTOM_DATA,result,t -> t.put(TAG,tag));
        }
        return result;
    }
    int indicator() {
        if (gauge==BILLET) return 1;
        if (!standardSection() || units<STANDARD*gauge) return 2;
        if (units==STANDARD*gauge) return gauge==100 ? 3 : 4;
        return gauge/10;
    }
    String label() {
        if (gauge==BILLET) return "热钢坯";
        if (!standardSection() || units<STANDARD*gauge) {
            // One millimetre is 10*gauge subunits: even recurring lengths stay exact.
            String shape=switch (industry.core.StockShape.classify(1000L*gauge,(long)gauge*gauge,10L*units,10L*gauge)) {
                case FOIL -> "钢箔";
                case STRIP -> "钢带";
                case THIN_PLATE -> "薄钢板";
                case PLATE -> "钢板";
                case THICK_PLATE -> "厚钢板";
                case FLAT_BAR -> "扁钢";
                case BAR -> "钢棒";
                case BLOCK -> "钢块";
            };
            return remnant ? shape+"余料" : shape;
        }
        if (units==STANDARD*gauge) return "标准钢板";
        return gauge==100 ? "长钢板" : "长厚钢板";
    }
    String lengthText() {
        return units%gauge==0 ? Integer.toString(units/gauge) : String.format(Locale.ROOT,"≈%.3f",lengthMm());
    }
    String dimensions() { return "100 × "+mm(gauge)+" × "+lengthText()+" mm"; }
    String massText() {
        return massText(java.math.BigDecimal.valueOf(units*785L,7));
    }
    static String massText(java.math.BigDecimal kg) {
        int power=kg.compareTo(java.math.BigDecimal.valueOf(1000))>=0 ? -3 : kg.compareTo(java.math.BigDecimal.ONE)>=0 ? 0 : 3;
        return kg.movePointRight(power).stripTrailingZeros().toPlainString()
                + (power<0 ? " t" : power==0 ? " kg" : " g");
    }
}
