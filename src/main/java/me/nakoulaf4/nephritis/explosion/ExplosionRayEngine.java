package me.nakoulaf4.nephritis.explosion;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import me.nakoulaf4.nephritis.world.BlockStateDryAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;

public final class ExplosionRayEngine {
    public static final int RAYS = 1352;
    private static final double[] SX = new double[RAYS];
    private static final double[] SY = new double[RAYS];
    private static final double[] SZ = new double[RAYS];

    static {
        int n = 0;
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                for (int k = 0; k < 16; k++) {
                    if (i == 0 || i == 15 || j == 0 || j == 15 || k == 0 || k == 15) {
                        double dx = i / 15.0F * 2.0F - 1.0F;
                        double dy = j / 15.0F * 2.0F - 1.0F;
                        double dz = k / 15.0F * 2.0F - 1.0F;
                        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        dx /= len;
                        dy /= len;
                        dz /= len;
                        SX[n] = dx * 0.3F;
                        SY[n] = dy * 0.3F;
                        SZ[n] = dz * 0.3F;
                        n++;
                    }
                }
            }
        }
        if (n != RAYS) throw new IllegalStateException("ray count " + n);
    }

    public static double reach(float radius) {
        return (Math.ceil(radius * 1.3F / 0.225F) + 2.0) * 0.30000001192092896 + 1.0;
    }

    static final class Grid {
        final int shift, dim, mask;
        final float[] cost;
        final long[] bits;
        final int[] touched;
        int nTouched;
        boolean busy;

        Grid(int shift) {
            this.shift = shift;
            this.dim = 1 << shift;
            this.mask = dim - 1;
            int vol = dim * dim * dim;
            this.cost = new float[vol];
            Arrays.fill(this.cost, Float.NaN);
            this.bits = new long[vol >> 6];
            this.touched = new int[vol];
        }

        void reset() {
            for (int i = 0; i < nTouched; i++) {
                int idx = touched[i];
                cost[idx] = Float.NaN;
                bits[idx >>> 6] = 0L;
            }
            nTouched = 0;
        }
    }

    private static final ThreadLocal<Grid[]> POOL = ThreadLocal.withInitial(() -> new Grid[] { new Grid(4), new Grid(5) });

    private static Grid acquire(int shift) {
        Grid g = POOL.get()[shift - 4];
        if (g.busy) return new Grid(shift);
        g.busy = true;
        return g;
    }

    private static void release(Grid g) {
        g.reset();
        g.busy = false;
    }

    private final Explosion explosion;
    private final Level level;
    private final ExplosionDamageCalculator calc;
    private final boolean callShould;
    private final boolean direct, strict, debugLevel;
    private long ck0 = Long.MIN_VALUE, ck1 = Long.MIN_VALUE;
    private LevelChunk ch0, ch1;
    private long[] order = new long[2048];
    private int nOrder;
    private Long2FloatOpenHashMap costMap;
    private LongOpenHashSet added;

    private ExplosionRayEngine(Explosion explosion, Level level, ExplosionDamageCalculator calc, boolean callShould,
                               boolean direct, boolean strict) {
        this.explosion = explosion;
        this.level = level;
        this.calc = calc;
        this.callShould = callShould;
        this.direct = direct;
        this.strict = strict;
        this.debugLevel = ExplosionOptimizer.isDebug(level);
    }

    public static Collection<BlockPos> compute(Explosion ex, Level level, ExplosionDamageCalculator calc,
                                               ExplosionCalcInfo info, boolean strict,
                                               double x, double y, double z, float radius, RandomSource rnd) {
        return new ExplosionRayEngine(ex, level, calc, info.callShould, info.directResistance(), strict)
            .run(x, y, z, radius, rnd, info.airShortcut);
    }

    public static void computePacked(Explosion ex, Level level, ExplosionDamageCalculator calc,
                                     ExplosionCalcInfo info,
                                     double x, double y, double z, float radius, RandomSource rnd,
                                     LongOpenHashSet out) {
        new ExplosionRayEngine(ex, level, calc, info.callShould, info.directResistance(), false)
            .runInto(x, y, z, radius, rnd, info.airShortcut, out);
    }

    private void record(long key) {
        if (nOrder == order.length) order = Arrays.copyOf(order, nOrder * 2);
        order[nOrder++] = key;
    }

    private void runCore(double x, double y, double z, float radius, RandomSource rnd, boolean airShortcut) {
        ExplosionStats.rayRuns++;
        int shift = radius <= 4.0F ? 4 : (radius <= 8.0F ? 5 : 0);
        Grid g = shift == 0 ? null : acquire(shift);
        try {
            final int minY = ExplosionOptimizer.minY(level);
            final int maxY = ExplosionOptimizer.maxYExclusive(level);
            int half = g == null ? 0 : g.dim >> 1;
            final int baseX = Mth.floor(x) - half;
            final int baseY = Mth.floor(y) - half;
            final int baseZ = Mth.floor(z) - half;
            final boolean allAir = g != null && airShortcut && !callShould && allAir(baseX, baseY, baseZ, g.dim, minY, maxY);
            if (allAir) {
                ExplosionStats.allAirRuns++;
                runAllAir(g, x, y, z, radius, rnd, minY, maxY, baseX, baseY, baseZ);
            } else {
                runGeneric(g, x, y, z, radius, rnd, minY, maxY, baseX, baseY, baseZ);
            }
        } finally {
            if (g != null) release(g);
        }
    }

    private Collection<BlockPos> run(double x, double y, double z, float radius, RandomSource rnd, boolean airShortcut) {
        runCore(x, y, z, radius, rnd, airShortcut);
        long t0 = System.nanoTime();
        Collection<BlockPos> out = strict ? new HashSet<>() : new ObjectArrayList<>(nOrder);
        for (int i = 0; i < nOrder; i++) out.add(BlockPos.of(order[i]));
        ExplosionStats.buildNanos += System.nanoTime() - t0;
        return out;
    }

    private void runInto(double x, double y, double z, float radius, RandomSource rnd, boolean airShortcut,
                         LongOpenHashSet out) {
        runCore(x, y, z, radius, rnd, airShortcut);
        long t0 = System.nanoTime();
        for (int i = 0; i < nOrder; i++) out.add(order[i]);
        ExplosionStats.buildNanos += System.nanoTime() - t0;
    }

    static final int MAXK = 96;
    static final float[] THRESH = new float[MAXK + 1];

    static int stepsLoop(float p) {
        int n = 0;
        while (p > 0.0F) {
            n++;
            p -= 0.22500001F;
        }
        return n;
    }

    static {
        THRESH[0] = Float.NEGATIVE_INFINITY;
        int hiBits = Float.floatToRawIntBits(1000.0F);
        for (int k = 1; k <= MAXK; k++) {
            int lo = 1, hi = hiBits;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (stepsLoop(Float.intBitsToFloat(mid)) >= k) hi = mid; else lo = mid + 1;
            }
            THRESH[k] = Float.intBitsToFloat(lo);
        }
    }

    static int stepCount(float p) {
        if (!(p > 0.0F)) return 0;
        if (p >= THRESH[MAXK]) return stepsLoop(p);
        int k = (int) (p * (1.0F / 0.22500001F));
        if (k > MAXK - 1) k = MAXK - 1;
        if (k < 1) k = 1;
        while (k < MAXK && THRESH[k + 1] <= p) k++;
        while (k > 0 && THRESH[k] > p) k--;
        return k;
    }

    private void runAllAir(Grid g, double x, double y, double z, float radius, RandomSource rnd,
                           int minY, int maxY, int baseX, int baseY, int baseZ) {
        if (ExplosionOptimizer.fastAirLoop) {
            runAllAirCounted(g, x, y, z, radius, rnd, minY, maxY, baseX, baseY, baseZ);
            return;
        }
        final long[] bits = g.bits;
        final int mask = ~g.mask, sh = g.shift;
        for (int r = 0; r < RAYS; r++) {
            float power = radius * (0.7F + rnd.nextFloat() * 0.6F);
            double xp = x, yp = y, zp = z;
            final double sx = SX[r], sy = SY[r], sz = SZ[r];
            while (power > 0.0F) {
                final int bx = Mth.floor(xp), by = Mth.floor(yp), bz = Mth.floor(zp);
                if (by < minY || by >= maxY) break;
                final int lx = bx - baseX, ly = by - baseY, lz = bz - baseZ;
                if (((lx | ly | lz) & mask) == 0) {
                    final int idx = (((lx << sh) | ly) << sh) | lz;
                    final int w = idx >>> 6;
                    final long bit = 1L << idx;
                    if ((bits[w] & bit) == 0L) {
                        bits[w] |= bit;
                        g.touched[g.nTouched++] = idx;
                        record(BlockPos.asLong(bx, by, bz));
                    }
                } else {
                    power = slowStep(bx, by, bz, power);
                }
                xp += sx;
                yp += sy;
                zp += sz;
                power -= 0.22500001F;
            }
        }
    }

    private void runAllAirCounted(Grid g, double x, double y, double z, float radius, RandomSource rnd,
                                  int minY, int maxY, int baseX, int baseY, int baseZ) {
        final long[] bits = g.bits;
        final int mask = ~g.mask, sh = g.shift;
        for (int r = 0; r < RAYS; r++) {
            final float power = radius * (0.7F + rnd.nextFloat() * 0.6F);
            final int n = stepCount(power);
            double xp = x, yp = y, zp = z;
            final double sx = SX[r], sy = SY[r], sz = SZ[r];
            final double span = n * 0.30000001192092896 + 1.0E-6;
            final boolean pos = x - span > 0.0 && y - span > 0.0 && z - span > 0.0;
            if (pos) ExplosionStats.airPosRays++;
            for (int s = 0; s < n; s++) {
                final int bx, by, bz;
                if (pos) {
                    bx = (int) xp;
                    by = (int) yp;
                    bz = (int) zp;
                } else {
                    bx = Mth.floor(xp);
                    by = Mth.floor(yp);
                    bz = Mth.floor(zp);
                }
                if (by < minY || by >= maxY) break;
                final int lx = bx - baseX, ly = by - baseY, lz = bz - baseZ;
                if (((lx | ly | lz) & mask) == 0) {
                    final int idx = (((lx << sh) | ly) << sh) | lz;
                    final int w = idx >>> 6;
                    final long bit = 1L << idx;
                    if ((bits[w] & bit) == 0L) {
                        bits[w] |= bit;
                        g.touched[g.nTouched++] = idx;
                        record(BlockPos.asLong(bx, by, bz));
                    }
                } else {
                    float pw = power;
                    for (int i = 0; i < s; i++) pw -= 0.22500001F;
                    ExplosionStats.airTailRays++;
                    airTail(g, xp, yp, zp, sx, sy, sz, pw, minY, maxY, baseX, baseY, baseZ);
                    break;
                }
                xp += sx;
                yp += sy;
                zp += sz;
            }
        }
    }

    private void airTail(Grid g, double xp, double yp, double zp, double sx, double sy, double sz, float power,
                         int minY, int maxY, int baseX, int baseY, int baseZ) {
        final long[] bits = g.bits;
        final int mask = ~g.mask, sh = g.shift;
        while (power > 0.0F) {
            final int bx = Mth.floor(xp), by = Mth.floor(yp), bz = Mth.floor(zp);
            if (by < minY || by >= maxY) break;
            final int lx = bx - baseX, ly = by - baseY, lz = bz - baseZ;
            if (((lx | ly | lz) & mask) == 0) {
                final int idx = (((lx << sh) | ly) << sh) | lz;
                final int w = idx >>> 6;
                final long bit = 1L << idx;
                if ((bits[w] & bit) == 0L) {
                    bits[w] |= bit;
                    g.touched[g.nTouched++] = idx;
                    record(BlockPos.asLong(bx, by, bz));
                }
            } else {
                power = slowStep(bx, by, bz, power);
            }
            xp += sx;
            yp += sy;
            zp += sz;
            power -= 0.22500001F;
        }
    }

    private void runGeneric(Grid g, double x, double y, double z, float radius, RandomSource rnd,
                            int minY, int maxY, int baseX, int baseY, int baseZ) {
        final float[] cost = g == null ? null : g.cost;
        final long[] bits = g == null ? null : g.bits;
        final int mask = g == null ? 0 : ~g.mask;
        final int sh = g == null ? 0 : g.shift;

        final int cbx = Mth.floor(x), cby = Mth.floor(y), cbz = Mth.floor(z);
        final boolean centreInWorld = cby >= minY && cby < maxY;
        boolean c0Known = false;
        float c0 = 0.0F;

        for (int r = 0; r < RAYS; r++) {
            float power = radius * (0.7F + rnd.nextFloat() * 0.6F);
            if (c0Known && !(power - c0 > 0.0F)) {
                continue;
            }
            double xp = x, yp = y, zp = z;
            final double sx = SX[r], sy = SY[r], sz = SZ[r];
            while (power > 0.0F) {
                final int bx = Mth.floor(xp), by = Mth.floor(yp), bz = Mth.floor(zp);
                if (by < minY || by >= maxY) break;
                final int lx = bx - baseX, ly = by - baseY, lz = bz - baseZ;
                if (g != null && ((lx | ly | lz) & mask) == 0) {
                    final int idx = (((lx << sh) | ly) << sh) | lz;
                    float c = cost[idx];
                    if (c != c) {
                        c = resolve(bx, by, bz);
                        cost[idx] = c;
                        g.touched[g.nTouched++] = idx;
                    }
                    power -= c;
                    if (power > 0.0F) {
                        final int w = idx >>> 6;
                        final long bit = 1L << idx;
                        if ((bits[w] & bit) == 0L) {
                            if (!callShould || shouldExplode(bx, by, bz, power)) {
                                bits[w] |= bit;
                                record(BlockPos.asLong(bx, by, bz));
                            }
                        }
                    }
                } else {
                    power = slowStep(bx, by, bz, power);
                }
                xp += sx;
                yp += sy;
                zp += sz;
                power -= 0.22500001F;
            }
            if (r == 0 && centreInWorld) {
                if (g != null) {
                    int idx = ((((cbx - baseX) << sh) | (cby - baseY)) << sh) | (cbz - baseZ);
                    c0 = cost[idx];
                } else {
                    c0 = costMap.get(BlockPos.asLong(cbx, cby, cbz));
                }
                c0Known = c0 == c0;
            }
        }
    }

    private boolean shouldExplode(int bx, int by, int bz, float power) {
        BlockPos p = new BlockPos(bx, by, bz);
        return calc.shouldBlockExplode(explosion, level, p, level.getBlockState(p), power);
    }

    private float slowStep(int bx, int by, int bz, float power) {
        if (costMap == null) {
            costMap = new Long2FloatOpenHashMap();
            costMap.defaultReturnValue(Float.NaN);
            added = new LongOpenHashSet();
        }
        final long key = BlockPos.asLong(bx, by, bz);
        float c = costMap.get(key);
        if (c != c) {
            c = resolve(bx, by, bz);
            costMap.put(key, c);
        }
        power -= c;
        if (power > 0.0F && !added.contains(key)) {
            if (!callShould || shouldExplode(bx, by, bz, power)) {
                added.add(key);
                record(key);
            }
        }
        return power;
    }

    private float resolve(int bx, int by, int bz) {
        LevelChunk ch = chunk(bx >> 4, bz >> 4);
        BlockState st;
        if (debugLevel) {
            st = ch.getBlockState(new BlockPos(bx, by, bz));
        } else {
            int si = ch.getSectionIndex(by);
            LevelChunkSection[] secs = ch.getSections();
            st = si >= 0 && si < secs.length && !secs[si].hasOnlyAir()
                ? secs[si].getBlockState(bx & 15, by & 15, bz & 15) : AIR;
        }
        if (direct) {
            ExplosionStats.resolveDirect++;
            if (st.isAir() && BlockStateDryAccess.isDry(st)) return 0.0F;
            FluidState fl = st.getFluidState();
            return (Math.max(st.getBlock().getExplosionResistance(), fl.getExplosionResistance()) + 0.3F) * 0.3F;
        }
        FluidState fl = st.getFluidState();
        ExplosionStats.resolveCalc++;
        Optional<Float> o = calc.getBlockExplosionResistance(explosion, level, new BlockPos(bx, by, bz), st, fl);
        return o.isPresent() ? (o.get() + 0.3F) * 0.3F : 0.0F;
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private LevelChunk chunk(int cx, int cz) {
        long k = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        if (k == ck0) return ch0;
        if (k == ck1) {
            LevelChunk t = ch1; ch1 = ch0; ck1 = ck0; ch0 = t; ck0 = k;
            return t;
        }
        LevelChunk c = level.getChunk(cx, cz);
        ch1 = ch0; ck1 = ck0; ch0 = c; ck0 = k;
        return c;
    }

    private boolean allAir(int bx, int by, int bz, int dim, int minY, int maxY) {
        if (!(level instanceof ServerLevel sl) || ExplosionOptimizer.isDebug(level)) return false;
        int y0 = Math.max(by, minY), y1 = Math.min(by + dim - 1, maxY - 1);
        if (y0 > y1) return true;
        for (int cx = bx >> 4; cx <= (bx + dim - 1) >> 4; cx++) {
            for (int cz = bz >> 4; cz <= (bz + dim - 1) >> 4; cz++) {
                LevelChunk c = sl.getChunkSource().getChunkNow(cx, cz);
                if (c == null) return false;
                LevelChunkSection[] secs = c.getSections();
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    int si = c.getSectionIndexFromSectionY(sy);
                    if (si < 0 || si >= secs.length || !secs[si].hasOnlyAir()) return false;
                }
            }
        }
        return true;
    }
}
