package me.nakoulaf4.nephritis.mixin;

import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import me.nakoulaf4.nephritis.entity.EntitySectionCacheAccess;
import me.nakoulaf4.nephritis.entity.NephritisThreadScratch;
import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import me.nakoulaf4.nephritis.world.RainColumnCache;
import me.nakoulaf4.nephritis.world.SectionBlockMeta;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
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
public abstract class EntityInsideAndStreamFastMixin implements EntitySectionCacheAccess {
    @Shadow public boolean noPhysics;
    @Shadow protected boolean wasTouchingWater;
    @Shadow protected Object2DoubleMap<?> fluidHeight;
    @Shadow private EntityDimensions dimensions;
    @Shadow public abstract Level level();
    @Shadow public abstract AABB getBoundingBox();
    @Shadow public abstract int getId();
    @Shadow public abstract int getBlockX();
    @Shadow public abstract int getBlockY();
    @Shadow public abstract int getBlockZ();
    @Shadow public abstract double getX();
    @Shadow public abstract double getEyeY();
    @Shadow public abstract double getZ();

    @Unique private Level nephritis$homeLevel;
    @Unique private LevelChunkSection nephritis$homeSec;
    @Unique private int nephritis$homeSx0;
    @Unique private int nephritis$homeSy0;
    @Unique private int nephritis$homeSz0;
    @Unique private int nephritis$homeSecVer = Integer.MIN_VALUE;
    @Unique private int nephritis$homeFlags;
    @Unique private long nephritis$homeSecTick = Long.MIN_VALUE;
    @Unique private long nephritis$homeTick = Long.MIN_VALUE;
    @Unique private AABB nephritis$homeBox;
    @Unique private int nephritis$homeBoxFlags;

    @Override
    public LevelChunk nephritis$getTickChunk(Level lvl, int cx, int cz) {
        return NephritisThreadScratch.get().getTickChunk(lvl, cx, cz);
    }

    @Override
    public int nephritis$getHomeSectionFlags(Level lvl, AABB box) {
        if (lvl == null || lvl.isClientSide() || box == null) return 0;
        long now = ServerTickClock.gameTime(lvl);
        LevelChunkSection sec = this.nephritis$homeSec;
        if (this.nephritis$homeBox == box && this.nephritis$homeTick == now && this.nephritis$homeLevel == lvl) {
            int bf = this.nephritis$homeBoxFlags;
            if (bf == 0) return 0;
            if (sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta
                && meta.nephritis$getWriteVersion() == this.nephritis$homeSecVer) {
                return bf;
            }
        }
        if (sec != null && this.nephritis$homeLevel == lvl && (now - this.nephritis$homeSecTick) < 1024L) {
            int sx0 = this.nephritis$homeSx0;
            int sy0 = this.nephritis$homeSy0;
            int sz0 = this.nephritis$homeSz0;
            if (box.minX >= sx0 && box.maxX < sx0 + 16
                && box.minY >= sy0 && box.maxY < sy0 + 16
                && box.minZ >= sz0 && box.maxZ < sz0 + 16) {
                if (sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
                    int ver = meta.nephritis$getWriteVersion();
                    if (ver != this.nephritis$homeSecVer) {
                        this.nephritis$homeFlags = SectionBlockMeta.computeHomeFlags(sec);
                        this.nephritis$homeSecVer = ver;
                    }
                    int f = this.nephritis$homeFlags;
                    this.nephritis$homeTick = now;
                    this.nephritis$homeBox = box;
                    this.nephritis$homeBoxFlags = f;
                    return f;
                }
                this.nephritis$homeTick = now;
                this.nephritis$homeBox = box;
                this.nephritis$homeBoxFlags = 0;
                return 0;
            }
        }
        return nephritis$refreshHomeSection(lvl, box, now);
    }

    @Unique
    private int nephritis$refreshHomeSection(Level lvl, AABB box, long now) {
        int bx = this.getBlockX();
        int by = this.getBlockY();
        int bz = this.getBlockZ();
        int sx0 = bx & ~15;
        int sy0 = by & ~15;
        int sz0 = bz & ~15;
        if (box.minX < sx0 || box.maxX >= sx0 + 16
            || box.minY < sy0 || box.maxY >= sy0 + 16
            || box.minZ < sz0 || box.maxZ >= sz0 + 16) {
            this.nephritis$homeLevel = lvl;
            this.nephritis$homeTick = now;
            this.nephritis$homeBox = box;
            this.nephritis$homeBoxFlags = 0;
            return 0;
        }
        LevelChunk chunk = NephritisThreadScratch.get().getTickChunk(lvl, bx >> 4, bz >> 4);
        if (chunk == null) return 0;
        int secIdx = lvl.getSectionIndex(by);
        LevelChunkSection[] secs = chunk.getSections();
        if (secIdx < 0 || secIdx >= secs.length) return 0;
        LevelChunkSection sec = secs[secIdx];
        if (sec == null || !(sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta)) {
            this.nephritis$homeSec = null;
            this.nephritis$homeLevel = lvl;
            this.nephritis$homeTick = now;
            this.nephritis$homeBox = box;
            this.nephritis$homeBoxFlags = 0;
            return 0;
        }
        int ver = meta.nephritis$getWriteVersion();
        int flags = SectionBlockMeta.computeHomeFlags(sec);
        this.nephritis$homeLevel = lvl;
        this.nephritis$homeSec = sec;
        this.nephritis$homeSx0 = sx0;
        this.nephritis$homeSy0 = sy0;
        this.nephritis$homeSz0 = sz0;
        this.nephritis$homeSecVer = ver;
        this.nephritis$homeFlags = flags;
        this.nephritis$homeSecTick = now;
        this.nephritis$homeTick = now;
        this.nephritis$homeBox = box;
        this.nephritis$homeBoxFlags = flags;
        return flags;
    }

    @Override
    public boolean nephritis$isPointNoClimbable(Level lvl, int bx, int by, int bz, long now) {
        LevelChunkSection sec = this.nephritis$homeSec;
        int sx0 = bx & ~15;
        int sy0 = by & ~15;
        int sz0 = bz & ~15;
        if (sec != null && this.nephritis$homeLevel == lvl
            && this.nephritis$homeSx0 == sx0 && this.nephritis$homeSy0 == sy0 && this.nephritis$homeSz0 == sz0
            && (now - this.nephritis$homeSecTick) < 1024L
            && sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta
            && meta.nephritis$getWriteVersion() == this.nephritis$homeSecVer) {
            return (this.nephritis$homeFlags & FLAG_NO_CLIMBABLE) != 0;
        }
        return nephritis$refreshPointNoClimbable(lvl, bx, by, bz, sx0, sy0, sz0, now);
    }

    @Unique
    private boolean nephritis$refreshPointNoClimbable(Level lvl, int bx, int by, int bz, int sx0, int sy0, int sz0, long now) {
        if (lvl == null || lvl.isClientSide()) return false;
        LevelChunk chunk = NephritisThreadScratch.get().getTickChunk(lvl, bx >> 4, bz >> 4);
        if (chunk == null) return false;
        int secIdx = lvl.getSectionIndex(by);
        LevelChunkSection[] secs = chunk.getSections();
        if (secIdx < 0 || secIdx >= secs.length) return false;
        LevelChunkSection sec = secs[secIdx];
        if (sec == null || !(sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta)) return false;
        int ver = meta.nephritis$getWriteVersion();
        int flags = SectionBlockMeta.computeHomeFlags(sec);
        this.nephritis$homeLevel = lvl;
        this.nephritis$homeSec = sec;
        this.nephritis$homeSx0 = sx0;
        this.nephritis$homeSy0 = sy0;
        this.nephritis$homeSz0 = sz0;
        this.nephritis$homeSecVer = ver;
        this.nephritis$homeFlags = flags;
        this.nephritis$homeSecTick = now - (this.getId() & 255);
        this.nephritis$homeBox = null;
        return (flags & FLAG_NO_CLIMBABLE) != 0;
    }

    @Override
    public boolean nephritis$isInFluidFast() {
        return this.wasTouchingWater || (this.fluidHeight != null && !this.fluidHeight.isEmpty());
    }

    @Override
    public boolean nephritis$isHomeUnitSpeedFactor() {
        Entity self = (Entity) (Object) this;
        if (!SectionBlockMeta.isSafeUnitSpeedMob(self)) return false;
        Level lvl = this.level();
        AABB box = this.getBoundingBox();
        int flags = nephritis$getHomeSectionFlags(lvl, box);
        if ((flags & FLAG_UNIT_SPEED) == 0) return false;
        int sx0 = this.nephritis$homeSx0;
        int sy0 = this.nephritis$homeSy0;
        int sz0 = this.nephritis$homeSz0;
        return box.minY - 1.0D >= sy0
            && box.minX >= sx0 + 1 && box.maxX <= sx0 + 15
            && box.minZ >= sz0 + 1 && box.maxZ <= sz0 + 15;
    }

    //? if <1.21.4 {
    @Inject(method = "checkInsideBlocks()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$skipEmptyInsideBlocks(CallbackInfo ci) {
        if (!SectionBlockMeta.isInsideSkipEnabled()) return;
        Entity self = (Entity) (Object) this;
        Level lvl = this.level();
        if (lvl == null || lvl.isClientSide()) return;
        if (SectionBlockMeta.entityOverridesOnInsideBlock(self)) return;
        AABB box = this.getBoundingBox();
        int flags = nephritis$getHomeSectionFlags(lvl, box);
        if ((flags & FLAG_NO_INSIDE) != 0) {
            ci.cancel();
            return;
        }
        if ((flags & FLAG_VALID) != 0) {
            return;
        }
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
            LevelChunk chunk = nephritis$getTickChunk(lvl, cx0, cz0);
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
            int flags = nephritis$getHomeSectionFlags(lvl, box);
            if ((flags & FLAG_NO_FIRE_LAVA) != 0) {
                return NEPHRITIS_FIRE_FREE;
            }
            if ((flags & FLAG_VALID) == 0) {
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
                    LevelChunk chunk = nephritis$getTickChunk(lvl, cx0, cz0);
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

    @Redirect(
        method = "isInRain()Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isRainingAt(Lnet/minecraft/core/BlockPos;)Z"),
        require = 0
    )
    private boolean nephritis$cachedIsRainingAt(Level level, BlockPos pos) {
        return RainColumnCache.isRainingAt(level, pos);
    }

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
        double ex = this.getX();
        double ey = this.getEyeY();
        double ez = this.getZ();
        double hw = w * 0.5D;
        double eMinX = ex - hw;
        double eMaxX = ex + hw;
        double eMinY = ey - 5.0E-7D;
        double eMaxY = ey + 5.0E-7D;
        double eMinZ = ez - hw;
        double eMaxZ = ez + hw;

        LevelChunkSection home = this.nephritis$homeSec;
        if (home != null && this.nephritis$homeLevel == lvl
            && (ServerTickClock.gameTime(lvl) - this.nephritis$homeSecTick) < 64L) {
            int sx0 = this.nephritis$homeSx0;
            int sy0 = this.nephritis$homeSy0;
            int sz0 = this.nephritis$homeSz0;
            if (eMinX >= sx0 && eMaxX < sx0 + 16
                && eMinY >= sy0 && eMaxY < sy0 + 16
                && eMinZ >= sz0 && eMaxZ < sz0 + 16) {
                int minY = Mth.floor(eMinY);
                int maxY = Mth.floor(eMaxY);
                if (SectionBlockMeta.isYBandAir(home, sy0 >> 4, minY, maxY)) {
                    cir.setReturnValue(false);
                    return;
                }
            }
        }

        int minX = Mth.floor(eMinX);
        int minY = Mth.floor(eMinY);
        int minZ = Mth.floor(eMinZ);
        int maxX = Mth.floor(eMaxX);
        int maxY = Mth.floor(eMaxY);
        int maxZ = Mth.floor(eMaxZ);

        BlockPos.MutableBlockPos mpos = null;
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
                        cachedChunk = nephritis$getTickChunk(lvl, cx, cz);
                        cachedSecs = cachedChunk != null ? cachedChunk.getSections() : null;
                    }
                    if (cachedSecs == null || sy < 0 || sy >= cachedSecs.length) continue;
                    LevelChunkSection sec = cachedSecs[sy];
                    if (sec == null || sec.hasOnlyAir() || SectionBlockMeta.isYBandAir(sec, y >> 4, y, y)) continue;
                    BlockState state = sec.getBlockState(lx, ly, z & 15);
                    if (state.isAir()) continue;
                    if (mpos == null) mpos = NephritisThreadScratch.get().mposWall;
                    mpos.set(x, y, z);
                    if (!state.isSuffocating(lvl, mpos)) continue;
                    VoxelShape col = state.getCollisionShape(lvl, mpos);
                    if (col.isEmpty()) continue;
                    if (col == Shapes.block()) {
                        if (eMaxX > x && eMinX < x + 1
                            && eMaxY > y && eMinY < y + 1
                            && eMaxZ > z && eMinZ < z + 1) {
                            cir.setReturnValue(true);
                            return;
                        }
                        continue;
                    }
                    if (eyeShape == null) eyeShape = Shapes.create(new AABB(eMinX, eMinY, eMinZ, eMaxX, eMaxY, eMaxZ));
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
