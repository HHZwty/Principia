package industry.optics;

/**
 * 四个固定频段上的辐射通量（W），或同形状的透射/吸收系数。
 * 第一版不模拟频段内的连续光谱；频段只用于区分滤光、吸收和信号通道。
 */
public record Spectrum(double uv, double visible, double nearIr, double midIr) {
    public static final int BANDS = 4;
    public static final Spectrum ZERO = new Spectrum(0, 0, 0, 0);
    public static final Spectrum ONE = new Spectrum(1, 1, 1, 1);

    public Spectrum {
        if (!Double.isFinite(uv) || !Double.isFinite(visible)
                || !Double.isFinite(nearIr) || !Double.isFinite(midIr)
                || uv < 0 || visible < 0 || nearIr < 0 || midIr < 0) {
            throw new IllegalArgumentException("频段通量必须是非负有限数");
        }
    }

    public static Spectrum of(double... bands) {
        if (bands.length != BANDS) throw new IllegalArgumentException("需要四个频段");
        return new Spectrum(bands[0], bands[1], bands[2], bands[3]);
    }

    public static Spectrum fill(double value) {
        if (!(value >= 0) || !Double.isFinite(value)) throw new IllegalArgumentException("系数无效");
        return new Spectrum(value, value, value, value);
    }

    public double band(int index) {
        return switch (index) {
            case 0 -> uv;
            case 1 -> visible;
            case 2 -> nearIr;
            case 3 -> midIr;
            default -> throw new IndexOutOfBoundsException(index);
        };
    }

    public double total() {
        return uv + visible + nearIr + midIr;
    }

    public boolean isZero() {
        return uv == 0 && visible == 0 && nearIr == 0 && midIr == 0;
    }

    public boolean allAtMost(double limit) {
        return uv <= limit && visible <= limit && nearIr <= limit && midIr <= limit;
    }

    public Spectrum plus(Spectrum other) {
        return new Spectrum(uv + other.uv, visible + other.visible,
                nearIr + other.nearIr, midIr + other.midIr);
    }

    public Spectrum times(double factor) {
        if (!Double.isFinite(factor) || factor < 0) throw new IllegalArgumentException("系数无效");
        return new Spectrum(uv * factor, visible * factor, nearIr * factor, midIr * factor);
    }

    public Spectrum hadamard(Spectrum factors) {
        return new Spectrum(uv * factors.uv, visible * factors.visible,
                nearIr * factors.nearIr, midIr * factors.midIr);
    }

    /** 逐频段取非负差，用于求吸收/截断系数，不把浮点负零误差带进损耗。 */
    public Spectrum remaining(Spectrum used) {
        return new Spectrum(Math.max(0, uv - used.uv), Math.max(0, visible - used.visible),
                Math.max(0, nearIr - used.nearIr), Math.max(0, midIr - used.midIr));
    }

    public boolean closeTo(Spectrum other, double tolerance) {
        return Math.abs(uv - other.uv) <= tolerance
                && Math.abs(visible - other.visible) <= tolerance
                && Math.abs(nearIr - other.nearIr) <= tolerance
                && Math.abs(midIr - other.midIr) <= tolerance;
    }
}
