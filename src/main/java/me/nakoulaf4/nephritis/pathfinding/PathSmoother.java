package me.nakoulaf4.nephritis.pathfinding;

import net.minecraft.core.BlockPos;

import java.util.Arrays;

final class PathSmoother {

    static final int LOOKAHEAD = 12;

    interface Floor {

        boolean plainStep(long from, long to);
    }

    private PathSmoother() {
    }

    static int[] smooth(long[] cells, boolean[] plain, Floor floor) {
        int n = cells.length;
        int[] keep = new int[n];
        int count = 0;
        keep[count++] = 0;
        int i = 0;
        while (i < n - 1) {
            int best = i + 1;
            int level = BlockPos.getY(cells[i]);
            int last = Math.min(n - 1, i + LOOKAHEAD);
            int onLevel = i;
            while (onLevel < last && BlockPos.getY(cells[onLevel + 1]) == level) onLevel++;
            int plainTo = i;
            while (plainTo < onLevel && plain[plainTo + 1]) plainTo++;

            for (int j = Math.min(onLevel, plainTo + 1); j >= i + 2; j--) {
                if (lineIsPlain(cells[i], cells[j], floor)) {
                    best = j;
                    break;
                }
            }
            keep[count++] = best;
            i = best;
        }
        return Arrays.copyOf(keep, count);
    }

    private static boolean lineIsPlain(long from, long to, Floor floor) {
        int x = BlockPos.getX(from);
        int z = BlockPos.getZ(from);
        int y = BlockPos.getY(from);
        int dx = BlockPos.getX(to) - x;
        int dz = BlockPos.getZ(to) - z;
        int sx = Integer.signum(dx);
        int sz = Integer.signum(dz);
        int nx = Math.abs(dx);
        int nz = Math.abs(dz);
        int ix = 0;
        int iz = 0;
        long current = from;
        while (ix < nx || iz < nz) {

            int order = ix == nx ? 1 : iz == nz ? -1 : Long.compare((long) (1 + 2 * ix) * nz, (long) (1 + 2 * iz) * nx);
            if (order < 0) {
                x += sx;
                ix++;
                long next = BlockPos.asLong(x, y, z);
                if (!floor.plainStep(current, next)) return false;
                current = next;
            } else if (order > 0) {
                z += sz;
                iz++;
                long next = BlockPos.asLong(x, y, z);
                if (!floor.plainStep(current, next)) return false;
                current = next;
            } else {

                long viaX = BlockPos.asLong(x + sx, y, z);
                long viaZ = BlockPos.asLong(x, y, z + sz);
                x += sx;
                z += sz;
                ix++;
                iz++;
                long next = BlockPos.asLong(x, y, z);
                if (!floor.plainStep(current, viaX) || !floor.plainStep(current, viaZ)
                    || !floor.plainStep(viaX, next) || !floor.plainStep(viaZ, next)) {
                    return false;
                }
                current = next;
            }
        }
        return true;
    }
}
