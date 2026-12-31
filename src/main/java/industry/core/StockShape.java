package industry.core;

/** Shape of rectangular stock for presentation only. Axes and processing direction stay unchanged. */
public enum StockShape {
    FOIL, STRIP, THIN_PLATE, PLATE, THICK_PLATE, FLAT_BAR, BAR, BLOCK;

    /** All three lengths use the same integer scale, including fractional stock lengths. */
    public static StockShape classify(long x,long y,long z,long unitsPerMm) {
        if (x<=0 || y<=0 || z<=0 || unitsPerMm<=0) throw new IllegalArgumentException("Invalid dimensions");
        long a=Math.max(Math.max(x,y),z), c=Math.min(Math.min(x,y),z);
        long b=Math.max(Math.min(x,y),Math.min(Math.max(x,y),z));
        // Integer quotients are exact for comparisons to integral thresholds.
        if (c<=unitsPerMm/5 && b/c>=10) return FOIL;
        if (c>unitsPerMm/5 && b/c>=5) {
            if (a/b>=20) return STRIP;
            if ((c-1)/unitsPerMm<3) return THIN_PLATE;
            if ((c-1)/unitsPerMm<10) return PLATE;
            return THICK_PLATE;
        }
        if (a/b>=5 && b/c<5) return b/c>=2 ? FLAT_BAR : BAR;
        return BLOCK;
    }
}
