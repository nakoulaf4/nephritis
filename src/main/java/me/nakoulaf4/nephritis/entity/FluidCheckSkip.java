package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.compat.ForeignMixinGuard;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.world.BlockStateDryAccess;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.function.Predicate;

public final class FluidCheckSkip {
    private static final String PROPERTY = "nephritis.entity.fluidskip";
    private static final Predicate<BlockState> HAS_FLUID = state -> !BlockStateDryAccess.isDry(state);
    private static final int MAX_DRY_CHECK_VOLUME = 27;
    private static volatile boolean enabled = readBoolean(PROPERTY, true);
    private static long skips;
    private static long checks;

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
        if (!enabled || ForeignMixinGuard.fluidSkipForeignMod() != null || entity == null) return false;
        Level level = entity.level();
        if (level == null) return false;
        checks++;
        if (entity.isInWater()) return false;

        AABB box = entity.getBoundingBox();
        int minX = Mth.floor(box.minX + 0.001D);
        int maxX = Mth.ceil(box.maxX - 0.001D) - 1;
        int minY = Mth.floor(box.minY + 0.001D);
        int maxY = Mth.ceil(box.maxY - 0.001D) - 1;
        int minZ = Mth.floor(box.minZ + 0.001D);
        int maxZ = Mth.ceil(box.maxZ - 0.001D) - 1;
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            skips++;
            return true;
        }

        int minCx = minX >> 4;
        int maxCx = maxX >> 4;
        int minCz = minZ >> 4;
        int maxCz = maxZ >> 4;
        int minSy = level.getSectionIndex(minY);
        int maxSy = level.getSectionIndex(maxY);

        if (minCx == maxCx && minCz == maxCz && minSy == maxSy) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(minCx, minCz);
            if (chunk == null) return false;
            LevelChunkSection[] sections = chunk.getSections();
            if (minSy < 0 || minSy >= sections.length) {
                skips++;
                return true;
            }
            LevelChunkSection section = sections[minSy];
            if (section == null || section.hasOnlyAir() || !sectionHasFluid(section)) {
                skips++;
                return true;
            }
            return probeSingleSection(section, minX, maxX, minY, maxY, minZ, maxZ);
        }

        return canSkipMultiSection(level, minX, maxX, minY, maxY, minZ, maxZ, minCx, maxCx, minCz, maxCz, minSy, maxSy);
        //? }
    }

    //? if <26.1 {
    private static boolean probeSingleSection(LevelChunkSection section, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        long vol = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (vol > MAX_DRY_CHECK_VOLUME) return false;
        for (int y = minY; y <= maxY; y++) {
            int ly = y & 15;
            for (int z = minZ; z <= maxZ; z++) {
                int lz = z & 15;
                for (int x = minX; x <= maxX; x++) {
                    if (!BlockStateDryAccess.isDry(section.getBlockState(x & 15, ly, lz))) {
                        return false;
                    }
                }
            }
        }
        skips++;
        return true;
    }

    private static boolean canSkipMultiSection(
        Level level, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
        int minCx, int maxCx, int minCz, int maxCz, int minSy, int maxSy
    ) {
        long vol = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        boolean allowBlockProbe = vol <= MAX_DRY_CHECK_VOLUME;

        for (int cx = minCx; cx <= maxCx; cx++) {
            int bx0 = Math.max(minX, cx << 4);
            int bx1 = Math.min(maxX, (cx << 4) + 15);
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return false;
                LevelChunkSection[] sections = chunk.getSections();
                int s0 = Math.max(0, minSy);
                int s1 = Math.min(sections.length - 1, maxSy);
                int bz0 = Math.max(minZ, cz << 4);
                int bz1 = Math.min(maxZ, (cz << 4) + 15);
                for (int sy = s0; sy <= s1; sy++) {
                    LevelChunkSection section = sections[sy];
                    if (section == null || section.hasOnlyAir() || !sectionHasFluid(section)) {
                        continue;
                    }
                    if (!allowBlockProbe) {
                        return false;
                    }
                    int secMinY = level.getSectionYFromSectionIndex(sy) << 4;
                    int by0 = Math.max(minY, secMinY);
                    int by1 = Math.min(maxY, secMinY + 15);
                    for (int y = by0; y <= by1; y++) {
                        int ly = y & 15;
                        for (int z = bz0; z <= bz1; z++) {
                            int lz = z & 15;
                            for (int x = bx0; x <= bx1; x++) {
                                if (!BlockStateDryAccess.isDry(section.getBlockState(x & 15, ly, lz))) {
                                    return false;
                                }
                            }
                        }
                    }
                }
            }
        }
        skips++;
        return true;
    }
    //? }

    public static String status() {
        //? if >=26.1 {
        /*return "NATIVE (MC 26.1+)";
        *///? } else {
        if (NephritisMixinPlugin.isSublevelPhysicsActive()) {
            return "YIELDED (" + NephritisMixinPlugin.detectedSublevelPhysicsMod() + ")";
        }
        String foreign = ForeignMixinGuard.fluidSkipForeignMod();
        if (foreign != null) {
            return "YIELDED (foreign:" + foreign + ")";
        }
        long s = skips;
        long c = checks;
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
