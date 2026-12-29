package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.NephritisThreadScratch;
import me.nakoulaf4.nephritis.world.SectionBlockMeta;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.stream.Stream;

@Mixin(value = Entity.class, priority = 900)
public abstract class EntityInsideAndStreamFastMixin {
    @Shadow public boolean noPhysics;
    @Shadow private EntityDimensions dimensions;
    @Shadow public abstract Level level();
    @Shadow public abstract AABB getBoundingBox();
    @Shadow public abstract Vec3 getEyePosition();

    //? if <1.21.4 {
    @Inject(method = "checkInsideBlocks()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$skipEmptyInsideBlocks(CallbackInfo ci) {
        if (!SectionBlockMeta.isInsideSkipEnabled()) return;
        Entity self = (Entity) (Object) this;
        Level lvl = this.level();
        if (lvl == null || lvl.isClientSide()) return;
        if (SectionBlockMeta.entityOverridesOnInsideBlock(self)) return;
        AABB box = this.getBoundingBox();
        int minX = Mth.floor(box.minX + 1.0E-7D);
        int minY = Mth.floor(box.minY + 1.0E-7D);
        int minZ = Mth.floor(box.minZ + 1.0E-7D);
        int maxX = Mth.floor(box.maxX - 1.0E-7D);
        int maxY = Mth.floor(box.maxY - 1.0E-7D);
        int maxZ = Mth.floor(box.maxZ - 1.0E-7D);
        int cx0 = minX >> 4, cx1 = maxX >> 4;
        int cz0 = minZ >> 4, cz1 = maxZ >> 4;
        int sy0 = lvl.getSectionIndex(minY), sy1 = lvl.getSectionIndex(maxY);
        if (cx0 == cx1 && cz0 == cz1 && sy0 == sy1) {
            LevelChunk chunk = lvl.getChunkSource().getChunkNow(cx0, cz0);
            if (chunk == null) return;
            LevelChunkSection[] secs = chunk.getSections();
            if (sy0 < 0 || sy0 >= secs.length || SectionBlockMeta.sectionHasNoInsideEffects(secs[sy0])) {
                ci.cancel();
            }
            return;
        }
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = lvl.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return;
                LevelChunkSection[] secs = chunk.getSections();
                for (int sy = sy0; sy <= sy1; sy++) {
                    if (sy >= 0 && sy < secs.length && !SectionBlockMeta.sectionHasNoInsideEffects(secs[sy])) {
                        return;
                    }
                }
            }
        }
        ci.cancel();
    }
    //? }

    //? if <1.21.5 {
    @Unique
    private static final Stream<BlockState> NEPHRITIS_FIRE_FREE = Stream.empty();

    @Redirect(
        method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockStatesIfLoaded(Lnet/minecraft/world/phys/AABB;)Ljava/util/stream/Stream;"
        ),
        require = 0
    )
    private Stream<BlockState> nephritis$skipFireLavaStream(Level lvl, AABB box) {
        if (lvl != null && !lvl.isClientSide() && box != null) {
            int minX = Mth.floor(box.minX);
            int minY = Mth.floor(box.minY);
            int minZ = Mth.floor(box.minZ);
            int maxX = Mth.floor(box.maxX);
            int maxY = Mth.floor(box.maxY);
            int maxZ = Mth.floor(box.maxZ);
            int cx0 = minX >> 4, cx1 = maxX >> 4;
            int cz0 = minZ >> 4, cz1 = maxZ >> 4;
            int sy0 = lvl.getSectionIndex(minY), sy1 = lvl.getSectionIndex(maxY);
            if (cx0 == cx1 && cz0 == cz1 && sy0 == sy1) {
                LevelChunk chunk = lvl.getChunkSource().getChunkNow(cx0, cz0);
                if (chunk != null) {
                    LevelChunkSection[] secs = chunk.getSections();
                    if (sy0 < 0 || sy0 >= secs.length || SectionBlockMeta.sectionHasNoFireOrLava(secs[sy0])) {
                        return NEPHRITIS_FIRE_FREE;
                    }
                }
            } else {
                boolean allClear = true;
                outer:
                for (int cx = cx0; cx <= cx1; cx++) {
                    for (int cz = cz0; cz <= cz1; cz++) {
                        LevelChunk chunk = lvl.getChunkSource().getChunkNow(cx, cz);
                        if (chunk == null) {
                            allClear = false;
                            break outer;
                        }
                        LevelChunkSection[] secs = chunk.getSections();
                        for (int sy = sy0; sy <= sy1; sy++) {
                            if (sy >= 0 && sy < secs.length && !SectionBlockMeta.sectionHasNoFireOrLava(secs[sy])) {
                                allClear = false;
                                break outer;
                            }
                        }
                    }
                }
                if (allClear) return NEPHRITIS_FIRE_FREE;
            }
        }
        return lvl.getBlockStatesIfLoaded(box);
    }

    @Redirect(
        method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/stream/Stream;noneMatch(Ljava/util/function/Predicate;)Z"
        ),
        require = 0
    )
    private boolean nephritis$fastFireNoneMatch(Stream<BlockState> stream, java.util.function.Predicate<BlockState> predicate) {
        if (stream == NEPHRITIS_FIRE_FREE) return true;
        return stream.noneMatch(predicate);
    }
    //? }

    @Inject(method = "isInWall()Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastIsInWall(CallbackInfoReturnable<Boolean> cir) {
        if (this.noPhysics) {
            cir.setReturnValue(false);
            return;
        }
        Level lvl = this.level();
        if (lvl == null || lvl.isClientSide()) return;
        //? if >=1.21 {
        /*float w = this.dimensions.width() * 0.8F;
        *///? } else {
        float w = this.dimensions.width * 0.8F;
        //? }
        AABB eyeBox = AABB.ofSize(this.getEyePosition(), w, 1.0E-6D, w);
        int minX = Mth.floor(eyeBox.minX);
        int minY = Mth.floor(eyeBox.minY);
        int minZ = Mth.floor(eyeBox.minZ);
        int maxX = Mth.floor(eyeBox.maxX);
        int maxY = Mth.floor(eyeBox.maxY);
        int maxZ = Mth.floor(eyeBox.maxZ);

        BlockPos.MutableBlockPos mpos = NephritisThreadScratch.get().mposWall;
        VoxelShape eyeShape = null;
        LevelChunk cachedChunk = null;
        int cachedCx = Integer.MIN_VALUE;
        int cachedCz = Integer.MIN_VALUE;
        LevelChunkSection[] cachedSecs = null;

        for (int y = minY; y <= maxY; y++) {
            int sy = lvl.getSectionIndex(y);
            int ly = y & 15;
            for (int x = minX; x <= maxX; x++) {
                int cx = x >> 4;
                int lx = x & 15;
                for (int z = minZ; z <= maxZ; z++) {
                    int cz = z >> 4;
                    if (cx != cachedCx || cz != cachedCz) {
                        cachedCx = cx;
                        cachedCz = cz;
                        cachedChunk = lvl.getChunkSource().getChunkNow(cx, cz);
                        cachedSecs = cachedChunk != null ? cachedChunk.getSections() : null;
                    }
                    if (cachedSecs == null || sy < 0 || sy >= cachedSecs.length) continue;
                    LevelChunkSection sec = cachedSecs[sy];
                    if (sec == null || sec.hasOnlyAir()) continue;
                    BlockState state = sec.getBlockState(lx, ly, z & 15);
                    if (state.isAir()) continue;
                    mpos.set(x, y, z);
                    if (!state.isSuffocating(lvl, mpos)) continue;
                    VoxelShape col = state.getCollisionShape(lvl, mpos);
                    if (col.isEmpty()) continue;
                    if (col == Shapes.block()) {
                        // Full 1x1x1 cube at (x,y,z) always overlaps eyeBox since (x,y,z) is in [floor(min), floor(max)]
                        if (eyeBox.maxX > x && eyeBox.minX < x + 1
                            && eyeBox.maxY > y && eyeBox.minY < y + 1
                            && eyeBox.maxZ > z && eyeBox.minZ < z + 1) {
                            cir.setReturnValue(true);
                            return;
                        }
                        continue;
                    }
                    if (eyeShape == null) eyeShape = Shapes.create(eyeBox);
                    if (Shapes.joinIsNotEmpty(col.move(x, y, z), eyeShape, BooleanOp.AND)) {
                        cir.setReturnValue(true);
                        return;
                    }
                }
            }
        }
        cir.setReturnValue(false);
    }
}
