package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

public final class FluidCheckSkip {
    private static final String PROPERTY = "nephritis.entity.fluidskip";
    private static final Predicate<BlockState> HAS_FLUID = state -> !state.getFluidState().isEmpty();
    private static volatile boolean enabled = readBoolean(PROPERTY, true);
    private static final AtomicLong skips = new AtomicLong();
    private static final AtomicLong checks = new AtomicLong();

    private FluidCheckSkip() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean canSkip(Entity entity) {
        //? if >=26.1 {
        /*return false;
        *///? } else {
        if (!enabled || entity == null) return false;
        Level level = entity.level();
        if (level == null) return false;
        checks.incrementAndGet();

        AABB box = entity.getBoundingBox().deflate(0.001D);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.ceil(box.maxX) - 1;
        int minY = Mth.floor(box.minY);
        int maxY = Mth.ceil(box.maxY) - 1;
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.ceil(box.maxZ) - 1;
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            skips.incrementAndGet();
            return true;
        }

        int minCx = minX >> 4;
        int maxCx = maxX >> 4;
        int minCz = minZ >> 4;
        int maxCz = maxZ >> 4;
        int minSy = level.getSectionIndex(minY);
        int maxSy = level.getSectionIndex(maxY);

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return false;
                LevelChunkSection[] sections = chunk.getSections();
                int s0 = Math.max(0, minSy);
                int s1 = Math.min(sections.length - 1, maxSy);
                for (int sy = s0; sy <= s1; sy++) {
                    LevelChunkSection section = sections[sy];
                    if (section != null && !section.hasOnlyAir() && sectionHasFluid(section)) {
                        return false;
                    }
                }
            }
        }
        skips.incrementAndGet();
        return true;
        //? }
    }

    public static String status() {
        //? if >=26.1 {
        /*return "NATIVE (MC 26.1+)";
        *///? } else {
        if (NephritisMixinPlugin.isSublevelPhysicsActive()) {
            return "YIELDED (" + NephritisMixinPlugin.detectedSublevelPhysicsMod() + ")";
        }
        long s = skips.get();
        long c = checks.get();
        double rate = c == 0L ? 0.0D : (100.0D * s) / c;
        String suffix = NephritisMixinPlugin.isGa2CompatActive() ? " [maybeHas/GA2]" : "";
        return (enabled ? "ON" : "OFF")
            + " skipped=" + s + "/" + c
            + String.format(java.util.Locale.ROOT, " (%.1f%%)", rate)
            + suffix;
        //? }
    }

    private static boolean sectionHasFluid(LevelChunkSection section) {
        if (section instanceof FluidSectionAccess access) {
            return access.nephritis$hasAnyFluid();
        }
        return section.maybeHas(HAS_FLUID);
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
