package me.nakoulaf4.nephritis.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

public final class SupportingBlockFastPath {
    private static final String PROPERTY = "nephritis.entity.supportingfastpath";
    private static volatile boolean enabled = readBoolean(PROPERTY, true);
    private static final ThreadLocal<BlockPos.MutableBlockPos> PROBE =
        ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final AtomicLong hits = new AtomicLong();
    private static final AtomicLong misses = new AtomicLong();

    private SupportingBlockFastPath() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static Optional<BlockPos> find(ServerLevel level, Entity entity, AABB box) {
        if (!enabled || entity == null || box == null) return null;
        if (box.maxY - box.minY > 1.0E-3D || Math.abs(entity.getY() - box.maxY) > 1.0E-4D) {
            misses.incrementAndGet();
            return null;
        }
        double ex = entity.getX();
        double ez = entity.getZ();
        int bx = Mth.floor(ex);
        int bz = Mth.floor(ez);
        int by = Mth.floor(box.minY);
        double fx = ex - bx;
        double fz = ez - bz;
        if (fx <= 1.0E-6D || fx >= 0.999999D || fz <= 1.0E-6D || fz >= 0.999999D) {
            misses.incrementAndGet();
            return null;
        }
        //? if >=1.21.4 {
        /*if (level.isOutsideBuildHeight(by)) {
        *///? } else {
        if (by < level.getMinBuildHeight() || by >= level.getMaxBuildHeight()) {
        //? }
            misses.incrementAndGet();
            return null;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null) {
            misses.incrementAndGet();
            return null;
        }
        int sectionIdx = level.getSectionIndex(by);
        LevelChunkSection[] sections = chunk.getSections();
        if (sectionIdx < 0 || sectionIdx >= sections.length) {
            misses.incrementAndGet();
            return null;
        }
        LevelChunkSection section = sections[sectionIdx];
        if (section == null || section.hasOnlyAir()) {
            misses.incrementAndGet();
            return null;
        }
        BlockState state = section.getBlockState(bx & 15, by & 15, bz & 15);
        if (state.isAir()) {
            misses.incrementAndGet();
            return null;
        }
        BlockPos.MutableBlockPos pos = PROBE.get();
        pos.set(bx, by, bz);
        if (state.isCollisionShapeFullBlock(level, pos)) {
            hits.incrementAndGet();
            return Optional.of(new BlockPos(bx, by, bz));
        }
        misses.incrementAndGet();
        return null;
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
