package me.nakoulaf4.nephritis.entity;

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
    private static final ThreadLocal<BlockPos.MutableBlockPos> SCRATCH_POS =
        ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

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

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState caveAir = Blocks.CAVE_AIR.defaultBlockState();
        BlockState voidAir = Blocks.VOID_AIR.defaultBlockState();

        ServerChunkCache chunkSource = level.getChunkSource();
        int curCx = Integer.MIN_VALUE;
        int curCz = Integer.MIN_VALUE;
        int curSecIdx = Integer.MIN_VALUE;
        LevelChunkSection[] curSections = null;
        LevelChunkSection curSection = null;
        boolean curSectionEmpty = true;

        BlockPos.MutableBlockPos mpos = null;
        CollisionContext collisionCtx = null;
        Vec3 fromVec = null;
        Vec3 toVec = null;

        int cx = bx >> 4;
        int cz = bz >> 4;
        LevelChunk chunk = chunkSource.getChunkNow(cx, cz);
        if (chunk == null) return -1;
        curCx = cx;
        curCz = cz;
        curSections = chunk.getSections();
        curSecIdx = level.getSectionIndex(by);
        if (curSecIdx >= 0 && curSecIdx < curSections.length) {
            curSection = curSections[curSecIdx];
            curSectionEmpty = (curSection == null || curSection.hasOnlyAir());
        } else {
            curSection = null;
            curSectionEmpty = true;
        }
        if (!curSectionEmpty) {
            BlockState state = curSection.getBlockState(bx & 15, by & 15, bz & 15);
            if (state != air && state != caveAir && state != voidAir) {
                mpos = SCRATCH_POS.get();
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

            cx = bx >> 4;
            cz = bz >> 4;
            boolean chunkChanged = (cx != curCx || cz != curCz);
            if (chunkChanged) {
                chunk = chunkSource.getChunkNow(cx, cz);
                if (chunk == null) return -1;
                curCx = cx;
                curCz = cz;
                curSections = chunk.getSections();
            }
            int secIdx = level.getSectionIndex(by);
            if (chunkChanged || secIdx != curSecIdx) {
                curSecIdx = secIdx;
                if (secIdx >= 0 && secIdx < curSections.length) {
                    curSection = curSections[secIdx];
                    curSectionEmpty = (curSection == null || curSection.hasOnlyAir());
                } else {
                    curSection = null;
                    curSectionEmpty = true;
                }
            }
            if (curSectionEmpty) continue;

            BlockState state = curSection.getBlockState(bx & 15, by & 15, bz & 15);
            if (state == air || state == caveAir || state == voidAir) continue;

            if (mpos == null) mpos = SCRATCH_POS.get();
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
}
