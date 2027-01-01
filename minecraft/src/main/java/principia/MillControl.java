package principia;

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
        Lane lane=Lane.of(n);
        return w.holdCause(lane.pos())==null && (mode==Mode.RUN || finishingStrip && mode==Mode.FINISH) && !w.reserved(lane)
                && n.a().supported() && n.b().supported() && sign(w,n)!=0
                && w.read(lane).orElseThrow().piece().isEmpty() && pending(w,n)==null;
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
