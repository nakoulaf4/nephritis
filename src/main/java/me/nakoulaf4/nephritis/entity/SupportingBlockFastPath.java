package me.nakoulaf4.nephritis.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.DirtPathBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SoulSandBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class SupportingBlockFastPath {
    private static final String PROPERTY = "nephritis.entity.supportingfastpath";
    private static volatile boolean enabled = readBoolean(PROPERTY, true);
    private static final ThreadLocal<BlockPos.MutableBlockPos> PROBE =
        ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final double[] FULL_CUBE_BOX = { 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D };
    private static final double[] NON_SIMPLE_BOX = new double[0];
    private static final ConcurrentHashMap<BlockState, double[]> STATIC_BOX_CACHE = new ConcurrentHashMap<>();

    private static final AtomicLong hits = new AtomicLong();
    private static final AtomicLong misses = new AtomicLong();

    private SupportingBlockFastPath() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    private static boolean isStaticSingleBoxBlock(Block block) {
        return block instanceof SlabBlock
            || block instanceof SoulSandBlock
            || block instanceof HoneyBlock
            || block == Blocks.FARMLAND
            || block instanceof DirtPathBlock
            || block instanceof CarpetBlock
            || block instanceof SnowLayerBlock;
    }

    private static double[] resolveSimpleBox(ServerLevel level, BlockPos.MutableBlockPos pos, BlockState state) {
        double[] cached = STATIC_BOX_CACHE.get(state);
        if (cached != null) return cached;
        if (state.isCollisionShapeFullBlock(level, pos)) {
            if (isVanillaBlock(state.getBlock())) {
                STATIC_BOX_CACHE.putIfAbsent(state, FULL_CUBE_BOX);
            }
            return FULL_CUBE_BOX;
        }
        Block block = state.getBlock();
        if (!isStaticSingleBoxBlock(block)) {
            return NON_SIMPLE_BOX;
        }
        VoxelShape col = state.getCollisionShape(level, pos);
        if (col.isEmpty()) {
            STATIC_BOX_CACHE.putIfAbsent(state, NON_SIMPLE_BOX);
            return NON_SIMPLE_BOX;
        }
        if (col == Shapes.block()) {
            STATIC_BOX_CACHE.putIfAbsent(state, FULL_CUBE_BOX);
            return FULL_CUBE_BOX;
        }
        List<AABB> aabbs = col.toAabbs();
        if (aabbs.size() == 1) {
            AABB b = aabbs.get(0);
            double[] arr = { b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ };
            STATIC_BOX_CACHE.putIfAbsent(state, arr);
            return arr;
        }
        STATIC_BOX_CACHE.putIfAbsent(state, NON_SIMPLE_BOX);
        return NON_SIMPLE_BOX;
    }

    private static boolean isVanillaBlock(Block block) {
        return block.getClass().getName().startsWith("net.minecraft.");
    }

    public static Optional<BlockPos> find(ServerLevel level, Entity entity, AABB box) {
        if (!enabled || entity == null || box == null) return null;
        if (box.maxY - box.minY > 1.0E-3D || Math.abs(entity.getY() - box.maxY) > 1.0E-4D) {
            misses.incrementAndGet();
            return null;
        }
        int by = Mth.floor(box.minY - 1.0E-7D);
        int byMax = Mth.floor(box.maxY + 1.0E-7D);
        //? if >=1.21.4 {
        /*if (level.isOutsideBuildHeight(by)) {
        *///? } else {
        if (by < level.getMinBuildHeight() || by >= level.getMaxBuildHeight()) {
        //? }
            misses.incrementAndGet();
            return null;
        }

        // Fast center-block hit (most common case: entity center strictly inside a full/single-box block)
        double ex = entity.getX();
        double ey = entity.getY();
        double ez = entity.getZ();
        int cbx = Mth.floor(ex);
        int cbz = Mth.floor(ez);
        int cby = Mth.floor(box.minY);
        double fx = ex - cbx;
        double fz = ez - cbz;

        int minX = Mth.floor(box.minX - 1.0E-7D);
        int maxX = Mth.floor(box.maxX + 1.0E-7D);
        int minZ = Mth.floor(box.minZ - 1.0E-7D);
        int maxZ = Mth.floor(box.maxZ + 1.0E-7D);

        int secIdx = level.getSectionIndex(cby);
        if (fx > 1.0E-6D && fx < 0.999999D && fz > 1.0E-6D && fz < 0.999999D) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(cbx >> 4, cbz >> 4);
            if (chunk != null) {
                LevelChunkSection[] sections = chunk.getSections();
                if (secIdx >= 0 && secIdx < sections.length) {
                    LevelChunkSection sec = sections[secIdx];
                    if (sec != null && !sec.hasOnlyAir()) {
                        BlockState state = sec.getBlockState(cbx & 15, cby & 15, cbz & 15);
                        if (!state.isAir()) {
                            BlockPos.MutableBlockPos mpos = PROBE.get();
                            mpos.set(cbx, cby, cbz);
                            double[] sb = resolveSimpleBox(level, mpos, state);
                            if (sb.length == 6) {
                                double bMinX = cbx + sb[0], bMinY = cby + sb[1], bMinZ = cbz + sb[2];
                                double bMaxX = cbx + sb[3], bMaxY = cby + sb[4], bMaxZ = cbz + sb[5];
                                if (ex > bMinX + 1.0E-6D && ex < bMaxX - 1.0E-6D
                                    && ez > bMinZ + 1.0E-6D && ez < bMaxZ - 1.0E-6D
                                    && box.minY < bMaxY && box.maxY > bMinY) {
                                    // Check if block above at cby+1 isn't closer (only if byMax > cby)
                                    if (byMax == cby) {
                                        hits.incrementAndGet();
                                        return Optional.of(new BlockPos(cbx, cby, cbz));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // General small footprint fast path (up to 2x2x2 blocks, avoiding BlockCollisions + AbstractIterator)
        if ((maxX - minX) > 2 || (maxZ - minZ) > 2 || (byMax - by) > 1) {
            misses.incrementAndGet();
            return null;
        }
        // Only handle if all touched blocks are inside the same chunk (95%+ of calls)
        int cx = minX >> 4;
        int cz = minZ >> 4;
        if (cx != (maxX >> 4) || cz != (maxZ >> 4)) {
            misses.incrementAndGet();
            return null;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            misses.incrementAndGet();
            return null;
        }
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos mpos = PROBE.get();

        double bestDistSq = Double.MAX_VALUE;
        int bestX = 0, bestY = 0, bestZ = 0;
        boolean found = false;

        for (int y = by; y <= byMax; y++) {
            int sIdx = level.getSectionIndex(y);
            if (sIdx < 0 || sIdx >= sections.length) continue;
            LevelChunkSection sec = sections[sIdx];
            if (sec == null || sec.hasOnlyAir()) continue;
            int ly = y & 15;
            for (int x = minX; x <= maxX; x++) {
                int lx = x & 15;
                for (int z = minZ; z <= maxZ; z++) {
                    BlockState st = sec.getBlockState(lx, ly, z & 15);
                    if (st.isAir()) continue;
                    mpos.set(x, y, z);
                    double[] sb = resolveSimpleBox(level, mpos, st);
                    if (sb.length != 6) {
                        // Complex shape (stairs, fence, etc.) or modded block: defer to exact vanilla BlockCollisions
                        misses.incrementAndGet();
                        return null;
                    }
                    if (box.minX < x + sb[3] && box.maxX > x + sb[0]
                        && box.minY < y + sb[4] && box.maxY > y + sb[1]
                        && box.minZ < z + sb[5] && box.maxZ > z + sb[2]) {
                        double dx = (x + 0.5D) - ex;
                        double dy = (y + 0.5D) - ey;
                        double dz = (z + 0.5D) - ez;
                        double dSq = dx * dx + dy * dy + dz * dz;
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestX = x;
                            bestY = y;
                            bestZ = z;
                            found = true;
                        }
                    }
                }
            }
        }
        hits.incrementAndGet();
        return found ? Optional.of(new BlockPos(bestX, bestY, bestZ)) : Optional.empty();
    }

    public static String status() {
        long h = hits.get();
        long m = misses.get();
        long total = h + m;
        double rate = total == 0L ? 0.0D : (100.0D * h) / total;
        return (enabled ? "ON" : "OFF")
            + " hits=" + h + "/" + total
            + String.format(java.util.Locale.ROOT, " (%.1f%%)", rate);
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
