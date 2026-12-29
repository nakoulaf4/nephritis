package me.nakoulaf4.nephritis.pathfinding.jps;

public final class Nbhd {
    private Nbhd() {}

    public static final int COMPUTED = 1 << 8;
    public static final int PLAIN = 1 << 9;

    public static int info(CellCache c, int x, int y, int z) {
        int b = c.blockIndex(x, y, z);
        int li = CellCache.local(x, y, z);
        int v = c.nbBlocks[b][li];
        return v != 0 ? v : infoAt(c, x, y, z, b, li);
    }

    public static int infoAt(CellCache c, int x, int y, int z, int b, int li) {
        int v = compute(c, x, y, z, b, li);
        c.nbBlocks[b][li] = (short) v;
        return v;
    }

    public static boolean plain(int info) {
        return (info & PLAIN) != 0;
    }

    public static int blocked(int info) {
        return info & 0xFF;
    }

    private static boolean blockedUpTo(CellCache c, int nx, int y, int nz) {
        for (int j = 1, n = Math.max(1, c.stepUp); j <= n; j++) {
            if (c.cell(nx, y + j, nz) != Terrain.BLOCKED) return false;
        }
        return true;
    }

    private static final int[] DELTA = new int[8];

    static {
        for (int i = 0; i < 8; i++) DELTA[i] = Moves.DX[i] + (Moves.DZ[i] << 3);
    }

    private static int compute(CellCache c, int x, int y, int z, int bIdx, int li) {
        byte[] dblk = c.dataBlocks[bIdx];
        int b = dblk[li] & 0xFF;
        if (b == 0) {
            b = (y < c.minY() || y > c.maxY()) ? 1 : c.classify(bIdx, li, x, y, z);
            dblk = c.dataBlocks[bIdx];
        }
        if (b < 3 || c.terrain().flags(b - 3) != 0) return COMPUTED;
        int mask = 0;
        int lx = x & 7, lz = z & 7;
        if (lx >= 1 && lx <= 6 && lz >= 1 && lz <= 6) {
            for (int i = 0; i < 8; i++) {
                int ni = li + DELTA[i];
                int u = dblk[ni] & 0xFF;
                if (u == 0) {
                    u = c.classify(bIdx, ni, x + Moves.DX[i], y, z + Moves.DZ[i]);
                    dblk = c.dataBlocks[bIdx];
                }
                if (u == b) continue;
                if (u == 1 && blockedUpTo(c, x + Moves.DX[i], y, z + Moves.DZ[i])) {
                    mask |= 1 << i;
                    continue;
                }
                return COMPUTED;
            }
            return COMPUTED | PLAIN | mask;
        }
        int t = b - 2;
        for (int i = 0; i < 8; i++) {
            int nx = x + Moves.DX[i], nz = z + Moves.DZ[i];
            int u = c.cell(nx, y, nz);
            if (u == t) continue;
            if (u == Terrain.BLOCKED && blockedUpTo(c, nx, y, nz)) {
                mask |= 1 << i;
                continue;
            }
            return COMPUTED;
        }
        return COMPUTED | PLAIN | mask;
    }
}
