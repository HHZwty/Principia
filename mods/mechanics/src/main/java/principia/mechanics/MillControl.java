package principia.mechanics;

import industry.core.Lane;
import industry.core.Nip;
import industry.core.Workshop;
import net.minecraft.nbt.CompoundTag;

/** Saved independently of the M1 snapshot. A stop never discards the piece. */
final class MillControl {
    enum Mode { RUN, FINISH, STOP, EMERGENCY }
    Mode mode=Mode.RUN;
    boolean reverse, auto;
    // A blocked plate belongs to its original outlet even if a gear or motor is removed.
    private int batchSign;
    int sign(Workshop w, Nip nip) {
        int forward=w.forwardFeedSign(nip);
        return reverse ? -forward : forward;
    }
    int batchSign(Nip nip) {
        // Saves before alpha.5 used only the geometric direction and the reverse switch.
        return batchSign!=0 ? batchSign : reverse ? -nip.feedSign() : nip.feedSign();
    }
    void receiving(int sign) { batchSign=sign; }
    Lane exit(Nip nip) { return Lane.of(nip).next(batchSign(nip)); }
    boolean feed(Workshop w,Nip nip,Steel input) {
        int direction=sign(w,nip);
        if (direction==0 || !w.feed(Lane.of(nip),direction,input.piece())) return false;
        batchSign=direction;
        return true;
    }
    boolean ready(Workshop w, Nip n) {
        return ready(w,n,false);
    }
    boolean ready(Workshop w, Nip n,boolean finishingStrip) {
        return unavailable(w,n,finishingStrip)==null;
    }
    private String unavailable(Workshop w,Nip n,boolean finishingStrip) {
        Lane lane=Lane.of(n);
        if (w.holdCause(lane.pos())!=null) return "轧机区块联锁";
        if (mode==Mode.EMERGENCY) return "轧机急停 · 复位后启动";
        if (mode==Mode.STOP) return "轧机未启动";
        if (mode==Mode.FINISH && !finishingStrip) return "轧机收尾停机";
        if (w.reserved(lane)) return "辊隙已被连轧占用";
        if (!n.a().supported() || !n.b().supported()) return "轧辊缺少支撑";
        if (sign(w,n)==0) return "检查双辊动力与旋向";
        if (w.read(lane).orElseThrow().piece().isPresent()) return "辊隙已有工件";
        return pending(w,n)==null ? null : "轧机出口有积料";
    }

    static final String THIN="来料不厚于辊隙";
    // Shared by dispatch and read-only belt diagnostics. Only dispatch records the batch sign.
    String refusal(Workshop w,Nip n,int direction,industry.core.Workpiece piece,boolean continuation) {
        if (!auto) return "轧机未开自动送料";
        String reason=unavailable(w,n,continuation);
        if (reason!=null) return reason;
        if (sign(w,n)!=direction) return "带子对着轧机出口";
        if (Steel.from(piece)==null) return "轧机不接受该工件";
        int gap=(int)Math.round(w.gapM(Lane.of(n)).orElseThrow()*10000);
        int gauge=Steel.gauge(piece);
        if (gauge<=gap) return THIN;
        return null;
    }
    Workshop.Output pending(Workshop w, Nip nip) {
        Lane exit=exit(nip);
        for (var o:w.pendingOutputs()) if (o.reason()==Workshop.Reason.EXIT && o.location().equals(exit)) return o;
        return null;
    }
    CompoundTag save() {
        var tag=new CompoundTag();
        tag.putString("mode",mode.name()); tag.putBoolean("reverse",reverse); tag.putBoolean("auto",auto);
        tag.putInt("batchSign",batchSign);
        return tag;
    }
    static MillControl load(CompoundTag tag) {
        var c=new MillControl();
        c.mode=Mode.valueOf(tag.getString("mode")); c.reverse=tag.getBoolean("reverse"); c.auto=tag.getBoolean("auto");
        c.batchSign=Integer.signum(tag.getInt("batchSign"));
        return c;
    }
}
