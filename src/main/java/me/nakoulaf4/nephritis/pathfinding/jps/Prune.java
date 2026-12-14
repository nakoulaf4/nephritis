package me.nakoulaf4.nephritis.pathfinding.jps;

public final class Prune {
    private Prune() {}

    private static final int[][] SUCC = new int[8][256];

    public static final int[] NATURAL = new int[8];

    public static int succ(int dIn, int blockedMask) {
        return SUCC[dIn][blockedMask];
    }

    static final boolean[] CSTOP = new boolean[4 << 10];

    private static boolean[][] free;
    private static int bestN, bestD;
    private static int[] altSeq = new int[10];
    private static int[] viaSeq;
    private static boolean pruned;

    private static boolean inside(int a, int b) {
        return a >= -1 && a <= 1 && b >= -1 && b <= 1;
    }

    private static boolean fr(int a, int b) {
        return inside(a, b) && free[a + 1][b + 1];
    }

    private static boolean legal(int a, int b, int k) {
        int na = a + Moves.DX[k], nb = b + Moves.DZ[k];
        if (!fr(na, nb)) return false;
        if ((k & 1) != 0) return fr(a + Moves.DX[k], b) && fr(a, b + Moves.DZ[k]);
        return true;
    }

    private static int build(int dIn, int blocked) {
        free = new boolean[3][3];
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) free[a + 1][b + 1] = true;
        for (int i = 0; i < 8; i++) if ((blocked >> i & 1) != 0) free[Moves.DX[i] + 1][Moves.DZ[i] + 1] = false;
        int pa = -Moves.DX[dIn], pb = -Moves.DZ[dIn];
        free[pa + 1][pb + 1] = true;
        int result = 0;

        boolean pxLegal = legal(pa, pb, (dIn));
        for (int k = 0; k < 8; k++) {
            if (!legal(0, 0, k)) continue;
            if (!pxLegal) {
                result |= 1 << k;
                continue;
            }
            int na = Moves.DX[k], nb = Moves.DZ[k];

            viaSeq = new int[] {dIn & 1 ^ 1, k & 1 ^ 1};
            int vo = viaSeq[0] + viaSeq[1], vd = 2 - vo;
            double viaCost = vo + vd * Moves.SQRT2;
            pruned = false;
            boolean[][] seen = new boolean[3][3];
            seen[1][1] = true;
            seen[pa + 1][pb + 1] = true;
            dfs(pa, pb, na, nb, seen, 0, 0, 0, viaCost);
            if (!pruned) result |= 1 << k;
        }
        return result;
    }

    private static void dfs(int a, int b, int ta, int tb, boolean[][] seen, int depth, int o, int d, double viaCost) {
        if (pruned) return;
        if (a == ta && b == tb) {
            double c = o + d * Moves.SQRT2;
            if (c < viaCost - 1e-9) {
                pruned = true;
            } else if (Math.abs(c - viaCost) <= 1e-9 && lexLess(altSeq, depth, viaSeq)) {
                pruned = true;
            }
            return;
        }
        for (int k = 0; k < 8; k++) {
            if (!legal(a, b, k)) continue;
            int na = a + Moves.DX[k], nb = b + Moves.DZ[k];
            if (seen[na + 1][nb + 1]) continue;
            seen[na + 1][nb + 1] = true;
            altSeq[depth] = (k & 1) ^ 1;
            dfs(na, nb, ta, tb, seen, depth + 1, o + ((k & 1) ^ 1), d + (k & 1), viaCost);
            seen[na + 1][nb + 1] = false;
        }
    }

    private static boolean lexLess(int[] alt, int len, int[] via) {
        int n = Math.min(len, via.length);
        for (int i = 0; i < n; i++) {
            if (alt[i] != via[i]) return alt[i] < via[i];
        }
        return len < via.length;
    }

    static {
        for (int d = 0; d < 8; d++) {
            NATURAL[d] = (d & 1) == 0 ? 1 << d : (1 << ((d + 7) & 7)) | (1 << d) | (1 << ((d + 1) & 7));
            for (int b = 0; b < 256; b++) SUCC[d][b] = build(d, b);
        }
        for (int c = 0; c < 4; c++) {
            int d = 2 * c;
            for (int v = 0; v < 1024; v++) {
                boolean plain = (v & Nbhd.PLAIN) != 0;
                CSTOP[(c << 10) | v] = !plain || (SUCC[d][v & 0xFF] & ~NATURAL[d]) != 0;
            }
        }
    }
}
