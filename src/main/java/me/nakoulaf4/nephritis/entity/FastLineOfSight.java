package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import me.nakoulaf4.nephritis.world.SectionBlockMeta;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class FastLineOfSight {
    private static final double MAX_DIST_SQR = 128.0D * 128.0D;

    private FastLineOfSight() {}

    public static int check(ServerLevel level, LivingEntity self, Entity target) {
        if (!SensingCache.isEnabled()) return -1;
        if (target == null || target.level() != level) return 0;

        double x1 = self.getX();
        double y1 = self.getEyeY();
        double z1 = self.getZ();
        double x2 = target.getX();
        double y2 = target.getEyeY();
        double z2 = target.getZ();

        double ddx = x2 - x1;
        double ddy = y2 - y1;
        double ddz = z2 - z1;
        if (ddx * ddx + ddy * ddy + ddz * ddz > MAX_DIST_SQR) {
            SensingCache.recordFastRay();
            return 0;
        }
        if (x1 == x2 && y1 == y2 && z1 == z2) {
            SensingCache.recordFastRay();
            return 1;
        }

        double endX = Mth.lerp(-1.0E-7D, x2, x1);
        double endY = Mth.lerp(-1.0E-7D, y2, y1);
        double endZ = Mth.lerp(-1.0E-7D, z2, z1);
        double startX = Mth.lerp(-1.0E-7D, x1, x2);
        double startY = Mth.lerp(-1.0E-7D, y1, y2);
        double startZ = Mth.lerp(-1.0E-7D, z1, z2);

        int bx = Mth.floor(startX);
        int by = Mth.floor(startY);
        int bz = Mth.floor(startZ);
        int endBy = Mth.floor(endY);
        int minRayY = Math.min(by, endBy);
        int maxRayY = Math.max(by, endBy);

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState caveAir = Blocks.CAVE_AIR.defaultBlockState();
        BlockState voidAir = Blocks.VOID_AIR.defaultBlockState();

        NephritisThreadScratch scratch = NephritisThreadScratch.get();
        int curCx = Integer.MIN_VALUE;
        int curCz = Integer.MIN_VALUE;
        int curSecY = Integer.MIN_VALUE;
        int curSecIdx = Integer.MIN_VALUE;
        LevelChunkSection[] curSections = null;
        LevelChunkSection curSection = null;
        boolean curSectionEmpty = true;
        long[] curNonAirBits = null;

        BlockPos.MutableBlockPos mpos = null;
        CollisionContext collisionCtx = null;
        Vec3 fromVec = null;
        Vec3 toVec = null;

        int cx = bx >> 4;
        int cz = bz >> 4;
        int secY = by >> 4;
        LevelChunk chunk = scratch.getTickChunk(level, cx, cz);
        if (chunk == null) return -1;
        curCx = cx;
        curCz = cz;
        curSecY = secY;
        curSections = chunk.getSections();
        curSecIdx = level.getSectionIndex(by);
        if (curSecIdx >= 0 && curSecIdx < curSections.length) {
            curSection = curSections[curSecIdx];
            curSectionEmpty = (curSection == null || curSection.hasOnlyAir()
                || SectionBlockMeta.isYBandAir(curSection, secY, minRayY, maxRayY));
            if (!curSectionEmpty && curSection instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
                curNonAirBits = meta.nephritis$getNonAirBits();
            }
        } else {
            curSection = null;
            curSectionEmpty = true;
        }
        if (!curSectionEmpty) {
            boolean maybeNonAir = true;
            if (curNonAirBits != null) {
                int bIdx = ((by & 15) << 8) | ((bz & 15) << 4) | (bx & 15);
                maybeNonAir = (curNonAirBits[bIdx >>> 6] & (1L << bIdx)) != 0L;
            }
            if (maybeNonAir) {
                BlockState state = curSection.getBlockState(bx & 15, by & 15, bz & 15);
                if (state != air && state != caveAir && state != voidAir) {
                    if (CubeCollisionFastPath.isSimpleCube(level, state)) {
                        if (clipUnitCube(x1, y1, z1, x2, y2, z2, bx, by, bz)) {
                            SensingCache.recordFastRay();
                            return 0;
                        }
                    } else {
                        mpos = scratch.mposLos;
                        mpos.set(bx, by, bz);
                        collisionCtx = CollisionContext.of(self);
                        VoxelShape shape = state.getCollisionShape(level, mpos, collisionCtx);
                        if (!shape.isEmpty()) {
                            fromVec = new Vec3(x1, y1, z1);
                            toVec = new Vec3(x2, y2, z2);
                            if (shape.clip(fromVec, toVec, mpos) != null) {
                                SensingCache.recordFastRay();
                                return 0;
                            }
                        }
                    }
                }
            }
        }

        double dx = endX - startX;
        double dy = endY - startY;
        double dz = endZ - startZ;
        int sx = Mth.sign(dx);
        int sy = Mth.sign(dy);
        int sz = Mth.sign(dz);
        double tDeltaX = sx == 0 ? Double.MAX_VALUE : (double) sx / dx;
        double tDeltaY = sy == 0 ? Double.MAX_VALUE : (double) sy / dy;
        double tDeltaZ = sz == 0 ? Double.MAX_VALUE : (double) sz / dz;
        double tMaxX = tDeltaX * (sx > 0 ? 1.0D - Mth.frac(startX) : Mth.frac(startX));
        double tMaxY = tDeltaY * (sy > 0 ? 1.0D - Mth.frac(startY) : Mth.frac(startY));
        double tMaxZ = tDeltaZ * (sz > 0 ? 1.0D - Mth.frac(startZ) : Mth.frac(startZ));

        if (curSectionEmpty) {
            double tExitX = sx == 0 ? Double.MAX_VALUE : (((sx > 0 ? ((curCx << 4) + 16) : (curCx << 4)) - startX) / dx);
            double tExitY = sy == 0 ? Double.MAX_VALUE : (((sy > 0 ? ((curSecY << 4) + 16) : (curSecY << 4)) - startY) / dy);
            double tExitZ = sz == 0 ? Double.MAX_VALUE : (((sz > 0 ? ((curCz << 4) + 16) : (curCz << 4)) - startZ) / dz);
            double tBound = Math.min(tExitX, Math.min(tExitY, tExitZ));
            if (tBound > 1.0D) {
                SensingCache.recordFastRay();
                return 1;
            }
            if (sx != 0 && tMaxX < tBound) {
                int k = (int) ((tBound - tMaxX) / tDeltaX);
                if (k > 0) { bx += sx * k; tMaxX += tDeltaX * k; }
            }
            if (sy != 0 && tMaxY < tBound) {
                int k = (int) ((tBound - tMaxY) / tDeltaY);
                if (k > 0) { by += sy * k; tMaxY += tDeltaY * k; }
            }
            if (sz != 0 && tMaxZ < tBound) {
                int k = (int) ((tBound - tMaxZ) / tDeltaZ);
                if (k > 0) { bz += sz * k; tMaxZ += tDeltaZ * k; }
            }
        }

        int curBaseX = curCx << 4;
        int curBaseY = curSecY << 4;
        int curBaseZ = curCz << 4;

        while (tMaxX <= 1.0D || tMaxY <= 1.0D || tMaxZ <= 1.0D) {
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    bx += sx;
                    tMaxX += tDeltaX;
                } else {
                    bz += sz;
                    tMaxZ += tDeltaZ;
                }
            } else if (tMaxY < tMaxZ) {
                by += sy;
                tMaxY += tDeltaY;
            } else {
                bz += sz;
                tMaxZ += tDeltaZ;
            }

            if ((((bx ^ curBaseX) | (by ^ curBaseY) | (bz ^ curBaseZ)) & ~15) != 0) {
                cx = bx >> 4;
                cz = bz >> 4;
                secY = by >> 4;
                boolean chunkChanged = (cx != curCx || cz != curCz);
                if (chunkChanged) {
                    chunk = scratch.getTickChunk(level, cx, cz);
                    if (chunk == null) return -1;
                    curCx = cx;
                    curCz = cz;
                    curBaseX = cx << 4;
                    curBaseZ = cz << 4;
                    curSections = chunk.getSections();
                }
                curSecY = secY;
                curBaseY = secY << 4;
                curSecIdx = level.getSectionIndex(by);
                curNonAirBits = null;
                if (curSecIdx >= 0 && curSecIdx < curSections.length) {
                    curSection = curSections[curSecIdx];
                    curSectionEmpty = (curSection == null || curSection.hasOnlyAir()
                        || SectionBlockMeta.isYBandAir(curSection, secY, minRayY, maxRayY));
                    if (!curSectionEmpty && curSection instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
                        curNonAirBits = meta.nephritis$getNonAirBits();
                    }
                } else {
                    curSection = null;
                    curSectionEmpty = true;
                }
                if (curSectionEmpty) {
                    double tExitX = sx == 0 ? Double.MAX_VALUE : (((sx > 0 ? (curBaseX + 16) : curBaseX) - startX) / dx);
                    double tExitY = sy == 0 ? Double.MAX_VALUE : (((sy > 0 ? (curBaseY + 16) : curBaseY) - startY) / dy);
                    double tExitZ = sz == 0 ? Double.MAX_VALUE : (((sz > 0 ? (curBaseZ + 16) : curBaseZ) - startZ) / dz);
                    double tBound = Math.min(tExitX, Math.min(tExitY, tExitZ));
                    if (tBound > 1.0D) {
                        SensingCache.recordFastRay();
                        return 1;
                    }
                    if (sx != 0 && tMaxX < tBound) {
                        int k = (int) ((tBound - tMaxX) / tDeltaX);
                        if (k > 0) { bx += sx * k; tMaxX += tDeltaX * k; }
                    }
                    if (sy != 0 && tMaxY < tBound) {
                        int k = (int) ((tBound - tMaxY) / tDeltaY);
                        if (k > 0) { by += sy * k; tMaxY += tDeltaY * k; }
                    }
                    if (sz != 0 && tMaxZ < tBound) {
                        int k = (int) ((tBound - tMaxZ) / tDeltaZ);
                        if (k > 0) { bz += sz * k; tMaxZ += tDeltaZ * k; }
                    }
                    continue;
                }
            } else if (curSectionEmpty) {
                continue;
            }

            if (curNonAirBits != null) {
                int bIdx = ((by & 15) << 8) | ((bz & 15) << 4) | (bx & 15);
                if ((curNonAirBits[bIdx >>> 6] & (1L << bIdx)) == 0L) continue;
            }
            BlockState state = curSection.getBlockState(bx & 15, by & 15, bz & 15);
            if (state == air || state == caveAir || state == voidAir) continue;

            if (CubeCollisionFastPath.isSimpleCube(level, state)) {
                if (clipUnitCube(x1, y1, z1, x2, y2, z2, bx, by, bz)) {
                    SensingCache.recordFastRay();
                    return 0;
                }
                continue;
            }

            if (mpos == null) mpos = NephritisThreadScratch.get().mposLos;
            mpos.set(bx, by, bz);
            if (collisionCtx == null) collisionCtx = CollisionContext.of(self);
            VoxelShape shape = state.getCollisionShape(level, mpos, collisionCtx);
            if (!shape.isEmpty()) {
                if (fromVec == null) {
                    fromVec = new Vec3(x1, y1, z1);
                    toVec = new Vec3(x2, y2, z2);
                }
                if (shape.clip(fromVec, toVec, mpos) != null) {
                    SensingCache.recordFastRay();
                    return 0;
                }
            }
        }

        SensingCache.recordFastRay();
        return 1;
    }

    private static boolean clipUnitCube(
        double x1, double y1, double z1,
        double x2, double y2, double z2,
        int bx, int by, int bz
    ) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        double tMin = 0.0D;
        double tMax = 1.0D;
        if (Math.abs(dx) < 1.0E-7D) {
            if (x1 < bx || x1 > bx + 1) return false;
        } else {
            double inv = 1.0D / dx;
            double t1 = (bx - x1) * inv;
            double t2 = (bx + 1 - x1) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return false;
        }
        if (Math.abs(dy) < 1.0E-7D) {
            if (y1 < by || y1 > by + 1) return false;
        } else {
            double inv = 1.0D / dy;
            double t1 = (by - y1) * inv;
            double t2 = (by + 1 - y1) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return false;
        }
        if (Math.abs(dz) < 1.0E-7D) {
            return z1 >= bz && z1 <= bz + 1;
        }
        double inv = 1.0D / dz;
        double t1 = (bz - z1) * inv;
        double t2 = (bz + 1 - z1) * inv;
        if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
        if (t1 > tMin) tMin = t1;
        if (t2 < tMax) tMax = t2;
        return tMin <= tMax;
    }
}
