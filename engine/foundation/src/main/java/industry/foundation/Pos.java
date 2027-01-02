package industry.foundation;

/** 方块格点。原型取一格为一米。 */
public record Pos(int x, int y, int z) implements Comparable<Pos> {
    public int coordinate(Axis axis) {
        return switch (axis) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        };
    }

    public Pos offset(Axis axis, int distance) {
        return switch (axis) {
            case X -> new Pos(x + distance, y, z);
            case Y -> new Pos(x, y + distance, z);
            case Z -> new Pos(x, y, z + distance);
        };
    }

    @Override
    public int compareTo(Pos other) {
        int c = Integer.compare(x, other.x);
        if (c == 0) c = Integer.compare(y, other.y);
        return c == 0 ? Integer.compare(z, other.z) : c;
    }
}
