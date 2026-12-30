package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.compat.ForeignMixinGuard;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.ConcretePowderBlock;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.GlazedTerracottaBlock;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.PoweredBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

public final class CubeCollisionFastPath {
    private static final String PROPERTY = "nephritis.entity.cubecollision";
    private static final double EPS = 1.0E-7D;
    private static final int SIDE = 8;
    private static final int CAPACITY = SIDE * SIDE * SIDE;
    private static final Predicate<BlockState> OVERHANG =
        state -> state.hasLargeCollisionShape() || state.is(Blocks.MOVING_PISTON);

    private static volatile boolean enabled = readBoolean(PROPERTY, true);
    private static long hits;
    private static long misses;

    static final class Scratch {
        final LevelChunkSection[] sections = new LevelChunkSection[8];
        final int[] x = new int[CAPACITY];
        final int[] y = new int[CAPACITY];
        final int[] z = new int[CAPACITY];
        int count;
        boolean busy;
    }

    private CubeCollisionFastPath() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static Vec3 collide(ServerLevel level, Entity entity, Vec3 delta) {
        if (!enabled || ForeignMixinGuard.cubeCollisionForeignMod() != null || entity == null || delta == null) return null;
        if (level.getClass() != ServerLevel.class || level.isDebug()) return null;
        //? if forge || neoforge {
        if (entity.isMultipartEntity()) {
            misses++;
            return null;
        }
        //? }
        double dx = delta.x;
        double dy = delta.y;
        double dz = delta.z;
        if (dx == 0.0D && dy == 0.0D && dz == 0.0D) return null;

        AABB box = entity.getBoundingBox();
        double minX = dx < 0.0D ? box.minX + dx : box.minX;
        double minY = dy < 0.0D ? box.minY + dy : box.minY;
        double minZ = dz < 0.0D ? box.minZ + dz : box.minZ;
        double maxX = dx > 0.0D ? box.maxX + dx : box.maxX;
        double maxY = dy > 0.0D ? box.maxY + dy : box.maxY;
        double maxZ = dz > 0.0D ? box.maxZ + dz : box.maxZ;

        //? if >=1.21.4 {
        /*int minBuild = level.getMinY();
        int maxBuild = level.getMaxY() + 1;
        *///? } else {
        int minBuild = level.getMinBuildHeight();
        int maxBuild = level.getMaxBuildHeight();
        //? }
        if (!(minX >= -30000000.0D && maxX <= 30000000.0D
            && minZ >= -30000000.0D && maxZ <= 30000000.0D
            && minY >= minBuild + 2 && maxY < maxBuild - 2)) {
            misses++;
            return null;
        }

        int ax = Mth.floor(minX - EPS);
        int bx = Mth.floor(maxX + EPS);
        int ay = Mth.floor(minY - EPS);
        int by = Mth.floor(maxY + EPS);
        int az = Mth.floor(minZ - EPS);
        int bz = Mth.floor(maxZ + EPS);
        if (bx - ax >= SIDE || by - ay >= SIDE || bz - az >= SIDE) {
            misses++;
            return null;
        }

        WorldBorder border = level.getWorldBorder();
        if (minX <= border.getMinX() + 16.0D || maxX >= border.getMaxX() - 16.0D
            || minZ <= border.getMinZ() + 16.0D || maxZ >= border.getMaxZ() - 16.0D) {
            if (border.isInsideCloseToBorder(entity, new AABB(minX, minY, minZ, maxX, maxY, maxZ))) {
                misses++;
                return null;
            }
        }

        Scratch s = NephritisThreadScratch.get().cube;
        if (s.busy) {
            misses++;
            return null;
        }
        s.busy = true;
        s.count = 0;
        double u = dx;
        double v = dy;
        double w = dz;
        boolean stepUpImpossible = false;
        float stepHeight = 0.0F;
        boolean mayStepUp = false;
        try {
            if (!collect(level, entity, s, ax, ay, az, bx, by, bz, minX, minY, minZ, maxX, maxY, maxZ)) {
                misses++;
                return null;
            }
            int count = s.count;
            if (count > 0) {
                double bMinX = box.minX;
                double bMinY = box.minY;
                double bMinZ = box.minZ;
                double bMaxX = box.maxX;
                double bMaxY = box.maxY;
                double bMaxZ = box.maxZ;
                if (v != 0.0D) {
                    v = clip(v, count, s.y, s.x, s.z, bMinY, bMaxY, bMinX, bMaxX, bMinZ, bMaxZ);
                    if (v != 0.0D) {
                        bMinY += v;
                        bMaxY += v;
                    }
                }
                boolean zFirst = Math.abs(w) > Math.abs(u);
                if (zFirst && w != 0.0D) {
                    w = clip(w, count, s.z, s.x, s.y, bMinZ, bMaxZ, bMinX, bMaxX, bMinY, bMaxY);
                    if (w != 0.0D) {
                        bMinZ += w;
                        bMaxZ += w;
                    }
                }
                if (u != 0.0D) {
                    u = clip(u, count, s.x, s.y, s.z, bMinX, bMaxX, bMinY, bMaxY, bMinZ, bMaxZ);
                    if (!zFirst && u != 0.0D) {
                        bMinX += u;
                        bMaxX += u;
                    }
                }
                if (!zFirst && w != 0.0D) {
                    w = clip(w, count, s.z, s.x, s.y, bMinZ, bMaxZ, bMinX, bMaxX, bMinY, bMaxY);
                }

                if (u != dx || w != dz) {
                    boolean landed = v != dy && dy < 0.0D;
                    stepHeight = entity.maxUpStep();
                    mayStepUp = stepHeight > 0.0F && (landed || entity.onGround());
                    if (!mayStepUp) {
                        stepUpImpossible = true;
                    } else {
                        double baseMinY = landed ? box.minY + v : box.minY;
                        double baseMaxY = landed ? box.maxY + v : box.maxY;
                        double stepMinY = baseMinY + stepHeight;
                        double su = dx;
                        double sw = dz;
                        double sbMinX = box.minX;
                        double sbMaxX = box.maxX;
                        double sbMinZ = box.minZ;
                        double sbMaxZ = box.maxZ;
                        if (zFirst && sw != 0.0D) {
                            sw = clipAlwaysBlocking(sw, count, s.z, s.x, s.y, sbMinZ, sbMaxZ, sbMinX, sbMaxX, stepMinY, baseMaxY);
                            if (sw != 0.0D) {
                                sbMinZ += sw;
                                sbMaxZ += sw;
                            }
                        }
                        if (su != 0.0D) {
                            su = clipAlwaysBlocking(su, count, s.x, s.z, s.y, sbMinX, sbMaxX, sbMinZ, sbMaxZ, stepMinY, baseMaxY);
                            if (!zFirst && su != 0.0D) {
                                sbMinX += su;
                                sbMaxX += su;
                            }
                        }
                        if (!zFirst && sw != 0.0D) {
                            sw = clipAlwaysBlocking(sw, count, s.z, s.x, s.y, sbMinZ, sbMaxZ, sbMinX, sbMaxX, stepMinY, baseMaxY);
                        }
                        if (su == u && sw == w) {
                            stepUpImpossible = true;
                        }
                    }
                }
            }
        } finally {
            s.busy = false;
        }

        if ((u != dx || w != dz) && !stepUpImpossible) {
            misses++;
            return null;
        }
        if (u != 0.0D || v != 0.0D || w != 0.0D || (u != dx || w != dz)) {
            if (!ColliderSkip.isWorldFreeOfCollidables(level, entity)) {
                AABB entityBox = (u != dx || w != dz)
                    ? box.expandTowards(dx, mayStepUp ? Math.max(dy, stepHeight) : dy, dz)
                    : box.expandTowards(u, v, w);
                List<VoxelShape> fastCol = ColliderSkip.tryFastEntityCollisions(level, entity, entityBox);
                boolean hasEntityCol = fastCol != null
                    ? !fastCol.isEmpty()
                    : !level.getEntityCollisions(entity, entityBox).isEmpty();
                if (hasEntityCol) {
                    misses++;
                    return null;
                }
            }
        }
        hits++;
        if (u == 0.0D && v == 0.0D && w == 0.0D) return Vec3.ZERO;
        if (u == dx && v == dy && w == dz) return delta;
        return new Vec3(u, v, w);
    }

    private static boolean collect(
        ServerLevel level,
        Entity entity,
        Scratch s,
        int ax, int ay, int az,
        int bx, int by, int bz,
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ
    ) {
        int cx0 = (ax - 1) >> 4;
        int cx1 = (bx + 1) >> 4;
        int cy0 = (ay - 1) >> 4;
        int cy1 = (by + 1) >> 4;
        int cz0 = (az - 1) >> 4;
        int cz1 = (bz + 1) >> 4;

        if (cx0 == cx1 && cy0 == cy1 && cz0 == cz1) {
            LevelChunk chunk = NephritisThreadScratch.get().getTickChunk(level, cx0, cz0);
            if (chunk == null || chunk.getClass() != LevelChunk.class) return false;
            int sIdx = level.getSectionIndex(cy0 << 4);
            LevelChunkSection[] chunkSections = chunk.getSections();
            if (sIdx < 0 || sIdx >= chunkSections.length) return false;
            LevelChunkSection section = chunkSections[sIdx];
            if (section == null || section.hasOnlyAir()) return true;
            if (hasSectionLocalOverhang(section, cx0, cy0, cz0, ax, ay, az, bx, by, bz)) {
                return false;
            }
            int yMask = 0xFFFF;
            long[] nonAirBits = null;
            if (section instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
                yMask = meta.nephritis$getNonAirYMask();
                nonAirBits = meta.nephritis$getNonAirBits();
            }
            for (int j = ay; j <= by; j++) {
                int lj = j & 15;
                if ((yMask & (1 << lj)) == 0) continue;
                int yBase = lj << 8;
                for (int k = az; k <= bz; k++) {
                    int lk = k & 15;
                    int yzBase = yBase | (lk << 4);
                    for (int i = ax; i <= bx; i++) {
                        int li = i & 15;
                        if (nonAirBits != null) {
                            int bIdx = yzBase | li;
                            if ((nonAirBits[bIdx >>> 6] & (1L << bIdx)) == 0L) continue;
                        }
                        BlockState state = section.getBlockState(li, lj, lk);
                        if (state.isAir()) continue;
                        if (!isSimpleCube(level, state)) return false;
                        if (minX < i + 1 && maxX > i && minY < j + 1 && maxY > j && minZ < k + 1 && maxZ > k) {
                            int idx = s.count++;
                            s.x[idx] = i;
                            s.y[idx] = j;
                            s.z[idx] = k;
                        }
                    }
                }
            }
            return true;
        }

        LevelChunkSection[] cached = s.sections;
        try {
            for (int cz = cz0; cz <= cz1; cz++) {
                for (int cx = cx0; cx <= cx1; cx++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null || chunk.getClass() != LevelChunk.class) return false;
                    LevelChunkSection[] chunkSections = chunk.getSections();
                    for (int cy = cy0; cy <= cy1; cy++) {
                        int sIdx = level.getSectionIndex(cy << 4);
                        if (sIdx < 0 || sIdx >= chunkSections.length) return false;
                        LevelChunkSection section = chunkSections[sIdx];
                        if (section == null || section.hasOnlyAir()) continue;
                        if (hasSectionLocalOverhang(section, cx, cy, cz, ax, ay, az, bx, by, bz)) {
                            return false;
                        }
                        cached[sectionSlot(cx, cy, cz)] = section;
                    }
                }
            }
            for (int k = az; k <= bz; k++) {
                for (int j = ay; j <= by; j++) {
                    for (int i = ax; i <= bx; i++) {
                        LevelChunkSection section = cached[sectionSlot(i >> 4, j >> 4, k >> 4)];
                        if (section == null) continue;
                        BlockState state = section.getBlockState(i & 15, j & 15, k & 15);
                        if (state.isAir()) continue;
                        if (!isSimpleCube(level, state)) return false;
                        if (minX < i + 1 && maxX > i && minY < j + 1 && maxY > j && minZ < k + 1 && maxZ > k) {
                            int idx = s.count++;
                            s.x[idx] = i;
                            s.y[idx] = j;
                            s.z[idx] = k;
                        }
                    }
                }
            }
            return true;
        } finally {
            Arrays.fill(cached, null);
        }
    }

    private static int sectionSlot(int cx, int cy, int cz) {
        return (cx & 1) | ((cy & 1) << 1) | ((cz & 1) << 2);
    }

    private static boolean hasSectionLocalOverhang(
        LevelChunkSection section,
        int cx, int cy, int cz,
        int ax, int ay, int az,
        int bx, int by, int bz
    ) {
        if (section instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
            byte state = meta.nephritis$getOverhangState();
            if (state == PathTypeFastAccess.OVERHANG_NONE) return false;
            if (state == PathTypeFastAccess.OVERHANG_UPWARD_ONLY) {
                return hasUpwardOverhangBelow(section, cx, cy, cz, ax, ay, az, bx, bz);
            }
            return hasLocalOverhangShell(section, cx, cy, cz, ax, ay, az, bx, by, bz);
        }
        return section.maybeHas(OVERHANG) && hasLocalOverhangShell(section, cx, cy, cz, ax, ay, az, bx, by, bz);
    }

    private static boolean hasUpwardOverhangBelow(
        LevelChunkSection section,
        int cx, int cy, int cz,
        int ax, int ay, int az,
        int bx, int bz
    ) {
        int ly = (ay - 1) - (cy << 4);
        if (ly < 0 || ly > 15) return false;
        int x0 = Math.max(0, ax - (cx << 4));
        int x1 = Math.min(15, bx - (cx << 4));
        int z0 = Math.max(0, az - (cz << 4));
        int z1 = Math.min(15, bz - (cz << 4));
        for (int k = z0; k <= z1; k++) {
            for (int i = x0; i <= x1; i++) {
                if (section.getBlockState(i, ly, k).hasLargeCollisionShape()) return true;
            }
        }
        return false;
    }

    private static boolean hasLocalOverhangShell(
        LevelChunkSection section,
        int cx, int cy, int cz,
        int ax, int ay, int az,
        int bx, int by, int bz
    ) {
        int baseX = cx << 4;
        int baseY = cy << 4;
        int baseZ = cz << 4;
        int minX = ax - 1, maxX = bx + 1;
        int minY = ay - 1, maxY = by + 1;
        int minZ = az - 1, maxZ = bz + 1;
        int x0 = Math.max(0, minX - baseX);
        int x1 = Math.min(15, maxX - baseX);
        int y0 = Math.max(0, minY - baseY);
        int y1 = Math.min(15, maxY - baseY);
        int z0 = Math.max(0, minZ - baseZ);
        int z1 = Math.min(15, maxZ - baseZ);
        for (int j = y0; j <= y1; j++) {
            int wy = baseY + j;
            int ey = (wy == minY || wy == maxY) ? 1 : 0;
            for (int k = z0; k <= z1; k++) {
                int wz = baseZ + k;
                int eyz = ey + ((wz == minZ || wz == maxZ) ? 1 : 0);
                for (int i = x0; i <= x1; i++) {
                    int wx = baseX + i;
                    int edges = eyz + ((wx == minX || wx == maxX) ? 1 : 0);
                    if (edges == 0 || edges == 3) continue;
                    BlockState st = section.getBlockState(i, j, k);
                    if (edges == 1 ? st.hasLargeCollisionShape() : st.is(Blocks.MOVING_PISTON)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean isSimpleCube(Level level, BlockState state) {
        Block b = state.getBlock();
        Class<?> c = b.getClass();
        boolean allowed = c == Block.class
            || b == Blocks.GRASS_BLOCK
            || b == Blocks.PODZOL
            || b == Blocks.MYCELIUM
            || b == Blocks.SAND
            || b == Blocks.RED_SAND
            || b == Blocks.GRAVEL
            || b == Blocks.ICE
            || b == Blocks.MAGMA_BLOCK
            || b == Blocks.GLASS
            || b == Blocks.BARRIER
            || b == Blocks.REDSTONE_LAMP
            || b == Blocks.TNT
            || b == Blocks.CRAFTING_TABLE
            || b == Blocks.BOOKSHELF
            || b == Blocks.NOTE_BLOCK
            || b == Blocks.JUKEBOX
            || b == Blocks.SPONGE
            || b == Blocks.WET_SPONGE
            || b == Blocks.SLIME_BLOCK
            || b == Blocks.MELON
            || b == Blocks.PUMPKIN
            || b == Blocks.CARVED_PUMPKIN
            || b == Blocks.JACK_O_LANTERN
            || c == RotatedPillarBlock.class
            || c == DropExperienceBlock.class
            || c == PoweredBlock.class
            || c == CommandBlock.class
            || c == StainedGlassBlock.class
            || c == GlazedTerracottaBlock.class
            || c == ConcretePowderBlock.class
            || c == InfestedBlock.class;
        if (!allowed || b.hasDynamicShape()) return false;
        return state.getCollisionShape(level, BlockPos.ZERO) == Shapes.block();
    }

    private static double clipAlwaysBlocking(
        double delta, int count,
        int[] a, int[] b, int[] y,
        double lo, double hi,
        double blo, double bhi,
        double stepMinY, double baseMaxY
    ) {
        for (int n = 0; n < count; n++) {
            if (Math.abs(delta) < EPS) return 0.0D;
            if (stepMinY + EPS >= y[n] + 1 || baseMaxY - EPS < y[n] || blo + EPS >= b[n] + 1 || bhi - EPS < b[n]) continue;
            if (delta > 0.0D && hi - EPS < a[n]) {
                double gap = a[n] - hi;
                if (gap >= -EPS) delta = Math.min(delta, gap);
            } else if (delta < 0.0D && lo + EPS >= a[n] + 1) {
                double gap = (a[n] + 1) - lo;
                if (gap <= EPS) delta = Math.max(delta, gap);
            }
        }
        return delta;
    }

    private static double clip(
        double delta, int count,
        int[] a, int[] b, int[] c,
        double lo, double hi,
        double blo, double bhi,
        double clo, double chi
    ) {
        for (int n = 0; n < count; n++) {
            if (Math.abs(delta) < EPS) return 0.0D;
            if (blo + EPS >= b[n] + 1 || bhi - EPS < b[n] || clo + EPS >= c[n] + 1 || chi - EPS < c[n]) continue;
            if (delta > 0.0D && hi - EPS < a[n]) {
                double gap = a[n] - hi;
                if (gap >= -EPS) delta = Math.min(delta, gap);
            } else if (delta < 0.0D && lo + EPS >= a[n] + 1) {
                double gap = (a[n] + 1) - lo;
                if (gap <= EPS) delta = Math.max(delta, gap);
            }
        }
        return delta;
    }

    public static String status() {
        String yielded = NephritisMixinPlugin.detectedMovementConflictMod();
        if (yielded != null) {
            return "YIELDED (" + yielded + ")";
        }
        String foreign = ForeignMixinGuard.cubeCollisionForeignMod();
        if (foreign != null) {
            return "YIELDED (foreign:" + foreign + ")";
        }
        long h = hits;
        long m = misses;
        long total = h + m;
        double rate = total == 0L ? 0.0D : (100.0D * h) / total;
        return (enabled ? "ON" : "OFF")
            + " hits=" + h + "/" + total
            + String.format(Locale.ROOT, " (%.1f%%)", rate);
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
