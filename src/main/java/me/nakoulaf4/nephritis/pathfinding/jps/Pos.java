package me.nakoulaf4.nephritis.pathfinding.jps;

public final class Pos {
    private Pos() {}

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) ((y + 2048) & 0xFFF);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    public static int y(long p) {
        return (int) (p & 0xFFF) - 2048;
    }

    public static double h(int dx, int dy, int dz) {
        dx = Math.abs(dx);
        dz = Math.abs(dz);
        double o = Math.max(dx, dz) + (Math.sqrt(2) - 1) * Math.min(dx, dz);
        return dy == 0 ? o : Math.sqrt(o * o + (double) dy * dy);
    }
}
