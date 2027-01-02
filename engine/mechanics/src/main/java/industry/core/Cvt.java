package industry.core;

/** Input is the reference shaft. Lock protects the setpoint, not shaft rotation. */
public record Cvt(boolean positiveOutput, double ratio, double target, boolean locked) {
    public static final double MIN=.5, MAX=2, STEP=.025;

    public Cvt {
        if (!valid(ratio) || !valid(target)) throw new IllegalArgumentException("CVT ratio out of range");
    }
    public static boolean valid(double value) { return value>=MIN && value<=MAX; }

    /** Decimal or fraction; invalid edits never become a clamped command. */
    public static double parse(String text) {
        if (text.length()>32) return Double.NaN;
        String[] terms=text.strip().split("/",-1);
        if (terms.length>2) return Double.NaN;
        double value=1;
        for (int i=0; i<terms.length; i++) {
            String term=terms[i].strip();
            if (!term.matches("[0-9]*[.]?[0-9]+")) return Double.NaN;
            double n=Double.parseDouble(term);
            value=i==0 ? n : value/n;
        }
        return valid(value) ? value : Double.NaN;
    }
    Cvt advance() {
        double delta=target-ratio;
        double next=Math.abs(delta)<=STEP+1e-14 ? target : ratio+Math.copySign(STEP,delta);
        return new Cvt(positiveOutput,next,target,locked);
    }
}
