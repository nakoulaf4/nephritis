package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.CubeCollisionFastPath;
import me.nakoulaf4.nephritis.entity.NephritisThreadScratch;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(value = PathNavigation.class, priority = 900)
public abstract class PathNavigationFastCacheMixin {
    @Shadow @Final protected Mob mob;
    @Shadow @Final protected Level level;
    @Shadow @Nullable protected Path path;
    @Shadow protected NodeEvaluator nodeEvaluator;
    @Shadow @Final private PathFinder pathFinder;
    @Shadow private float maxVisitedNodesMultiplier;
    @Shadow @Nullable private BlockPos targetPos;
    @Shadow private int reachRange;

    @Shadow protected abstract boolean canUpdatePath();
    @Shadow protected abstract double getGroundY(Vec3 pos);

    @Redirect(
        method = {"doStuckDetection", "recomputePath"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"),
        require = 0
    )
    private long nephritis$fastNavGameTime(Level level) {
        return ServerTickClock.gameTime(level);
    }

    @Redirect(
        method = "followThePath",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;getGroundY(Lnet/minecraft/world/phys/Vec3;)D"),
        require = 0
    )
    private double nephritis$fastGroundY(PathNavigation self, Vec3 pos) {
        if (self.getClass() == GroundPathNavigation.class && ServerTickClock.isCurrentServerLevel(this.level)) {
            int bx = Mth.floor(pos.x);
            int by = Mth.floor(pos.y) - 1;
            int bz = Mth.floor(pos.z);
            LevelChunk chunk = NephritisThreadScratch.get().getTickChunk(this.level, bx >> 4, bz >> 4);
            if (chunk != null) {
                int secIdx = chunk.getSectionIndex(by);
                LevelChunkSection[] secs = chunk.getSections();
                if (secIdx >= 0 && secIdx < secs.length) {
                    LevelChunkSection sec = secs[secIdx];
                    if (sec == null || sec.hasOnlyAir()) {
                        return pos.y;
                    }
                    BlockState below = sec.getBlockState(bx & 15, by & 15, bz & 15);
                    if (below.isAir()) {
                        return pos.y;
                    }
                    if (CubeCollisionFastPath.isSimpleCube(this.level, below)) {
                        return (double) by + 1.0D;
                    }
                }
            }
        }
        return this.getGroundY(pos);
    }

    @Inject(
        method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastCachedCreatePath(
        Set<BlockPos> targets,
        int regionOffset,
        boolean offsetUpward,
        int accuracy,
        float followRange,
        CallbackInfoReturnable<Path> cir
    ) {
        if (targets.isEmpty()) return;
        //? if >=1.21.4 {
        /*if (this.mob.getY() < (double) this.level.getMinY()) return;
        *///? } else {
        if (this.mob.getY() < (double) this.level.getMinBuildHeight()) return;
        //? }
        if (!this.canUpdatePath()) return;
        if (this.path != null && !this.path.isDone() && targets.contains(this.targetPos)) {
            cir.setReturnValue(this.path);
            return;
        }
        int maxVisitedNodes = ((PathFinderAccessor) this.pathFinder).nephritis$maxVisitedNodes();
        Path fast = JpsPathEngine.findCachedNoRegion(
            this.nodeEvaluator,
            maxVisitedNodes,
            this.mob,
            targets,
            followRange,
            accuracy,
            this.maxVisitedNodesMultiplier
        );
        if (fast == JpsPathEngine.DECLINED) return;
        if (fast != null && fast.getTarget() != null) {
            this.targetPos = fast.getTarget();
            this.reachRange = accuracy;
        }
        cir.setReturnValue(fast);
    }
}
