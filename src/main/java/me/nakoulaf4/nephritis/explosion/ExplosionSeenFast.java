package me.nakoulaf4.nephritis.explosion;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;

public final class ExplosionSeenFast {
    private static final int SCAN_LIMIT = 512;
    private static final ThreadLocal<Long2ObjectOpenHashMap<VoxelShape>> SHAPES =
        ThreadLocal.withInitial(() -> new Long2ObjectOpenHashMap<>(256));

    private record Key(Level level, Class<?> cls, double cx, double cy, double cz, double x0, double y0, double z0,
                       double x1, double y1, double z1, double ey, double fall, boolean desc) {}

    private static final HashMap<Key, Float> EXPOSURE = new HashMap<>();
    private static int cacheEpoch = Integer.MIN_VALUE;
    private static long cacheTime = Long.MIN_VALUE;
    private static Level cacheLevel;

    private ExplosionSeenFast() {}

    public static void clearCache() {
        EXPOSURE.clear();
        cacheLevel = null;
        cacheEpoch = Integer.MIN_VALUE;
        cacheTime = Long.MIN_VALUE;
    }

    public static boolean finiteBox(Entity e) {
        AABB b = e.getBoundingBox();
        return Double.isFinite(b.minX) && Double.isFinite(b.minY) && Double.isFinite(b.minZ)
            && Double.isFinite(b.maxX) && Double.isFinite(b.maxY) && Double.isFinite(b.maxZ);
    }

    public static float seenPercent(Vec3 center, Entity entity) {
        Level level = entity.level();
        Class<?> cls = entity.getClass();
        if ((cls != PrimedTnt.class && cls != ItemEntity.class)
            || !ExplosionOptimizer.exposureCache
            || !ExplosionOptimizer.isServerThread(level)) {
            return compute(center, entity);
        }
        long time = ServerTickClock.gameTime(level);
        int curEpoch = ExplosionSeenCache.blockEpoch();
        if (cacheEpoch != curEpoch || cacheTime != time || cacheLevel != level || EXPOSURE.size() > 4096) {
            EXPOSURE.clear();
            cacheEpoch = curEpoch;
            cacheTime = time;
            cacheLevel = level;
        }
        AABB b = entity.getBoundingBox();
        Key k = new Key(level, cls, center.x, center.y, center.z, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ,
            entity.getY(), (double) entity.fallDistance, entity.isDescending());
        Float v = EXPOSURE.get(k);
        if (v != null) {
            ExplosionStats.seenExposureHits++;
            return v;
        }
        float r = compute(center, entity);
        if (cacheEpoch == ExplosionSeenCache.blockEpoch()) EXPOSURE.put(k, r);
        return r;
    }

    private static float compute(Vec3 center, Entity entity) {
        AABB aabb = entity.getBoundingBox();
        double d = 1.0 / ((aabb.maxX - aabb.minX) * 2.0 + 1.0);
        double e = 1.0 / ((aabb.maxY - aabb.minY) * 2.0 + 1.0);
        double f = 1.0 / ((aabb.maxZ - aabb.minZ) * 2.0 + 1.0);
        double g = (1.0 - Math.floor(1.0 / d) * d) / 2.0;
        double h = (1.0 - Math.floor(1.0 / f) * f) / 2.0;
        if (d < 0.0 || e < 0.0 || f < 0.0) {
            return 0.0F;
        }
        Level level = entity.level();
        CollisionContext ctx = CollisionContext.of(entity);
        boolean useMap = ExplosionColliderMap.applies(entity);

        if (regionFree(level, center, aabb, g, h, ctx, useMap)) {
            ExplosionStats.seenFastA++;
            int i = 0;
            for (double k = 0.0; k <= 1.0; k += d)
                for (double l = 0.0; l <= 1.0; l += e)
                    for (double m = 0.0; m <= 1.0; m += f)
                        i++;
            return (float) i / i;
        }

        ExplosionStats.seenFastB++;
        Long2ObjectOpenHashMap<VoxelShape> shapes = SHAPES.get();
        shapes.clear();
        Dda dda = new Dda(level, ctx, shapes);
        dda.mapOn = useMap && ExplosionColliderMap.readyFor(level, center);
        int i = 0, j = 0;
        for (double k = 0.0; k <= 1.0; k += d) {
            for (double l = 0.0; l <= 1.0; l += e) {
                for (double m = 0.0; m <= 1.0; m += f) {
                    double n = Mth.lerp(k, aabb.minX, aabb.maxX);
                    double o = Mth.lerp(l, aabb.minY, aabb.maxY);
                    double p = Mth.lerp(m, aabb.minZ, aabb.maxZ);
                    Vec3 from = new Vec3(n + g, o, p + h);
                    if (!dda.hits(from, center)) {
                        i++;
                    }
                    j++;
                }
            }
        }
        return (float) i / j;
    }

    private static boolean regionFree(Level level, Vec3 c, AABB bb, double g, double h, CollisionContext ctx, boolean useMap) {
        if (!(level instanceof ServerLevel sl)) return false;
        double loX = Math.min(bb.minX, c.x), hiX = Math.max(bb.maxX + g, c.x);
        double loY = Math.min(bb.minY, c.y), hiY = Math.max(bb.maxY, c.y);
        double loZ = Math.min(bb.minZ, c.z), hiZ = Math.max(bb.maxZ + h, c.z);
        double mx = 1e-6 * (hiX - loX + 1.0), my = 1e-6 * (hiY - loY + 1.0), mz = 1e-6 * (hiZ - loZ + 1.0);
        int x0 = Mth.floor(loX - mx), x1 = Mth.floor(hiX + mx);
        int y0 = Mth.floor(loY - my), y1 = Mth.floor(hiY + my);
        int z0 = Mth.floor(loZ - mz), z1 = Mth.floor(hiZ + mz);
        int minY = ExplosionOptimizer.minY(level), maxY = ExplosionOptimizer.maxYExclusive(level) - 1;
        int cy0 = Math.max(y0, minY), cy1 = Math.min(y1, maxY);
        if (cy0 > cy1) return true;

        long volume = (long) (x1 - x0 + 1) * (cy1 - cy0 + 1) * (z1 - z0 + 1);
        boolean allAirSections = true;
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                LevelChunk ch = sl.getChunkSource().getChunkNow(cx, cz);
                if (ch == null) return false;
                LevelChunkSection[] secs = ch.getSections();
                for (int sy = cy0 >> 4; sy <= cy1 >> 4; sy++) {
                    if (!secs[ch.getSectionIndexFromSectionY(sy)].hasOnlyAir()) {
                        allAirSections = false;
                    }
                }
            }
        }
        if (allAirSections) return true;
        if (useMap) {
            int q = ExplosionColliderMap.query(level, c, x0, y0, z0, x1, y1, z1);
            if (q == 1) {
                ExplosionStats.seenMapFree++;
                return true;
            }
            if (q == 0) return false;
        }
        if (volume > SCAN_LIMIT) return false;

        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                LevelChunk ch = sl.getChunkSource().getChunkNow(x >> 4, z >> 4);
                for (int y = cy0; y <= cy1; y++) {
                    p.set(x, y, z);
                    BlockState st = ch.getBlockState(p);
                    if (!st.getCollisionShape(level, p, ctx).isEmpty()) return false;
                }
            }
        }
        return true;
    }

    private static final class Dda {
        final Level level;
        final CollisionContext ctx;
        final Long2ObjectOpenHashMap<VoxelShape> shapes;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        final int minY, maxY;
        long ck = Long.MIN_VALUE;
        LevelChunk ch;
        boolean mapOn;

        Dda(Level level, CollisionContext ctx, Long2ObjectOpenHashMap<VoxelShape> shapes) {
            this.level = level;
            this.ctx = ctx;
            this.shapes = shapes;
            this.minY = ExplosionOptimizer.minY(level);
            this.maxY = ExplosionOptimizer.maxYExclusive(level);
        }

        boolean hits(Vec3 from, Vec3 to) {
            if (from.equals(to)) return false;
            double d = Mth.lerp(-1.0E-7, to.x, from.x);
            double e = Mth.lerp(-1.0E-7, to.y, from.y);
            double f = Mth.lerp(-1.0E-7, to.z, from.z);
            double g = Mth.lerp(-1.0E-7, from.x, to.x);
            double h = Mth.lerp(-1.0E-7, from.y, to.y);
            double i = Mth.lerp(-1.0E-7, from.z, to.z);
            int j = Mth.floor(g);
            int k = Mth.floor(h);
            int l = Mth.floor(i);
            if (test(j, k, l, from, to)) return true;
            double m = d - g;
            double n = e - h;
            double o = f - i;
            int p = Mth.sign(m);
            int q = Mth.sign(n);
            int r = Mth.sign(o);
            double s = p == 0 ? Double.MAX_VALUE : p / m;
            double t = q == 0 ? Double.MAX_VALUE : q / n;
            double u = r == 0 ? Double.MAX_VALUE : r / o;
            double v = s * (p > 0 ? 1.0 - Mth.frac(g) : Mth.frac(g));
            double w = t * (q > 0 ? 1.0 - Mth.frac(h) : Mth.frac(h));
            double x = u * (r > 0 ? 1.0 - Mth.frac(i) : Mth.frac(i));
            while (v <= 1.0 || w <= 1.0 || x <= 1.0) {
                if (v < w) {
                    if (v < x) {
                        j += p;
                        v += s;
                    } else {
                        l += r;
                        x += u;
                    }
                } else if (w < x) {
                    k += q;
                    w += t;
                } else {
                    l += r;
                    x += u;
                }
                if (test(j, k, l, from, to)) return true;
            }
            return false;
        }

        private boolean test(int x, int y, int z, Vec3 from, Vec3 to) {
            if (mapOn && ExplosionColliderMap.cell(x, y, z) == 0) {
                ExplosionStats.seenMapCellSkips++;
                return false;
            }
            long key = BlockPos.asLong(x, y, z);
            VoxelShape shape = shapes.get(key);
            pos.set(x, y, z);
            if (shape == null) {
                BlockState st;
                if (y < minY || y >= maxY) {
                    st = Blocks.VOID_AIR.defaultBlockState();
                } else {
                    long k = ((long) (x >> 4) << 32) ^ ((z >> 4) & 0xFFFFFFFFL);
                    if (k != ck) {
                        ch = level.getChunk(x >> 4, z >> 4);
                        ck = k;
                    }
                    st = ch.getBlockState(pos);
                }
                shape = st.getCollisionShape(level, pos, ctx);
                shapes.put(key, shape);
            }
            if (shape.isEmpty()) return false;
            if (shape == FULL) {
                ExplosionStats.seenFullCube++;
                return fullCubeHit(from, to, x, y, z);
            }
            return shape.clip(from, to, pos) != null;
        }
    }

    private static final VoxelShape FULL = Shapes.block();

    static boolean fullCubeHit(Vec3 from, Vec3 to, int bx, int by, int bz) {
        double vx = to.x - from.x, vy = to.y - from.y, vz = to.z - from.z;
        if (vx * vx + vy * vy + vz * vz < 1.0E-7) return false;
        double px = from.x + vx * 0.001 - bx, py = from.y + vy * 0.001 - by, pz = from.z + vz * 0.001 - bz;
        if (cubeIndex(px) == 0 && cubeIndex(py) == 0 && cubeIndex(pz) == 0) return true;
        double d = to.x - from.x, e = to.y - from.y, f = to.z - from.z;
        double minX = bx, minY = by, minZ = bz, maxX = 1.0 + bx, maxY = 1.0 + by, maxZ = 1.0 + bz;
        if (d > 1.0E-7) {
            if (face(d, e, f, minX, minY, maxY, minZ, maxZ, from.x, from.y, from.z)) return true;
        } else if (d < -1.0E-7) {
            if (face(d, e, f, maxX, minY, maxY, minZ, maxZ, from.x, from.y, from.z)) return true;
        }
        if (e > 1.0E-7) {
            if (face(e, f, d, minY, minZ, maxZ, minX, maxX, from.y, from.z, from.x)) return true;
        } else if (e < -1.0E-7) {
            if (face(e, f, d, maxY, minZ, maxZ, minX, maxX, from.y, from.z, from.x)) return true;
        }
        if (f > 1.0E-7) {
            return face(f, d, e, minZ, minX, maxX, minY, maxY, from.z, from.x, from.y);
        } else if (f < -1.0E-7) {
            return face(f, d, e, maxZ, minX, maxX, minY, maxY, from.z, from.x, from.y);
        }
        return false;
    }

    private static int cubeIndex(double v) {
        return Mth.floor(Mth.clamp(v * 1, -1.0, 1));
    }

    private static boolean face(double d, double e, double f, double g, double h, double i, double j, double k,
                                double l, double m, double n) {
        double o = (g - l) / d;
        double p = m + o * e;
        double q = n + o * f;
        return 0.0 < o && o < 1.0 && h - 1.0E-7 < p && p < i + 1.0E-7 && j - 1.0E-7 < q && q < k + 1.0E-7;
    }
}
