package me.nakoulaf4.nephritis.pathfinding.jps;

public final class Moves {
    private Moves() {}

    public static final int NONE = Integer.MIN_VALUE;

    public static final int PIT = Integer.MIN_VALUE + 1;
    public static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
    public static final int[] DZ = {0, 1, 1, 1, 0, -1, -1, -1};
    public static final double SQRT2 = Math.sqrt(2);
    private static final double[] CARD_LEN = new double[9];
    private static final double[] DIAG_LEN = new double[9];

    static {
        for (int dy = 0; dy < CARD_LEN.length; dy++) {
            CARD_LEN[dy] = Math.sqrt(1.0 + (double) dy * dy);
            DIAG_LEN[dy] = Math.sqrt(2.0 + (double) dy * dy);
        }
    }

    public static int landing(CellCache c, int stepUp, int maxFall, int x, int y, int z, int dx, int dz) {
        int nx = x + dx, nz = z + dz;
        int t = c.cell(nx, y, nz);
        if (t > 0) {
            byte[] fl = c.floors;
            if (fl != null && fl[t - 1] > c.jumpSlack && fl[t - 1] - floorOf(c, x, y, z) > c.jump16) return NONE;
            return settle(c, nx, y, nz, t);
        }
        if (t == Terrain.OPEN) {
            for (int k = 1; k <= maxFall; k++) {
                int u = c.cell(nx, y - k, nz);
                if (u > 0) return y - k;
                if (u != Terrain.OPEN) return y - k >= c.minY() ? PIT : NONE;
            }
            return y - maxFall - 1 >= c.minY() ? PIT : NONE;
        }
        if (stepUp > 0 && c.cell(x, y + 1, z) != Terrain.BLOCKED) {
            if (c.floors != null) {
                int cur = floorOf(c, x, y, z);
                if (cur < c.blockedSlack && c.blockedFloor16(nx, y, nz) - cur > c.jump16) return NONE;
            }
            return climb(c, stepUp, x, y, z, dx, dz);
        }
        return NONE;
    }

    private static int floorOf(CellCache c, int x, int y, int z) {
        int here = c.cell(x, y, z);
        return here > 0 ? c.floors[here - 1] : 0;
    }

    private static int climb(CellCache c, int stepUp, int x, int y, int z, int dx, int dz) {
        int here = c.cell(x, y, z);
        Terrain terrain = c.terrain();
        if (here > 0 && (terrain.flags(here - 1) & Terrain.FLAG_NO_STEP_UP) != 0) return NONE;
        byte[] fl = c.floors;
        int cur = fl != null && here > 0 ? fl[here - 1] : 0;
        int nx = x + dx, nz = z + dz;
        for (int k = 1; k <= stepUp; k++) {
            int u = c.cell(nx, y + k, nz);
            if (u > 0) {
                int rel = fl == null ? 0 : fl[u - 1];
                if (fl != null && 16 * k + rel - cur > c.jump16) return NONE;
                if (k == 1 && terrain.needsHeadroom(u - 1) && !c.headroom(dx != 0 && dz != 0 ? x + dx : x, y, z, rel)) return NONE;
                return settle(c, nx, y + k, nz, u);
            }
            if (u != Terrain.BLOCKED) return NONE;
            if (fl != null && 16 * k - cur > c.jump16) return NONE;
        }
        return NONE;
    }

    private static int settle(CellCache c, int x, int y, int z, int code) {
        Terrain t = c.terrain();
        while ((t.flags(code - 1) & Terrain.FLAG_DESCEND) != 0) {
            int below = c.cell(x, y - 1, z);
            if (below <= 0) break;
            y--;
            code = below;
        }
        return y;
    }

    public static boolean diagonalOk(CellCache c, Config cfg, int x, int y, int z, int dx, int dz, int yd) {
        if (yd == NONE || yd == PIT) return false;
        int ya = landing(c, cfg.maxStepUp, cfg.maxFall, x, y, z, dx, 0);
        if (ya == NONE || ya > y) return false;
        int yb = landing(c, cfg.maxStepUp, cfg.maxFall, x, y, z, 0, dz);
        return diagonalOk(c, x, y, z, dx, dz, yd, ya, yb);
    }

    public static boolean diagonalOk(CellCache c, int x, int y, int z, int dx, int dz, int yd, int ya, int yb) {
        if (yd == NONE || yd == PIT) return false;
        if (ya == NONE || ya > y) return false;
        if (yb == NONE || yb > y) return false;
        Terrain t = c.terrain();
        return (ya == PIT || (t.flags(c.cell(x + dx, ya, z) - 1) & Terrain.FLAG_NO_DIAGONAL) == 0)
                && (yb == PIT || (t.flags(c.cell(x, yb, z + dz) - 1) & Terrain.FLAG_NO_DIAGONAL) == 0)
                && (t.flags(c.cell(x + dx, yd, z + dz) - 1) & Terrain.FLAG_NO_DIAGONAL) == 0;
    }

    public static int move(CellCache c, Config cfg, int x, int y, int z, int d) {
        int dx = DX[d], dz = DZ[d];
        int yl = landing(c, cfg.maxStepUp, cfg.maxFall, x, y, z, dx, dz);
        if (yl == NONE || yl == PIT) return NONE;
        if ((d & 1) != 0 && !diagonalOk(c, cfg, x, y, z, dx, dz, yl)) return NONE;
        return yl;
    }

    public static double length(int d, int dy) {
        int ady = dy < 0 ? -dy : dy;
        if (ady < CARD_LEN.length) {
            return (d & 1) != 0 ? DIAG_LEN[ady] : CARD_LEN[ady];
        }
        double h2 = (d & 1) != 0 ? 2.0 : 1.0;
        return Math.sqrt(h2 + (double) dy * dy);
    }

    public static double cost(CellCache c, int d, int dy, int x, int yl, int z) {
        return length(d, dy) + c.terrain().malus(c.cell(x + DX[d], yl, z + DZ[d]) - 1);
    }
}
