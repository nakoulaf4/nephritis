package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import me.nakoulaf4.nephritis.pathfinding.jps.Handle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(value = PathFinder.class, priority = 900)
public abstract class PathFinderMixin {
    @Shadow @Final private NodeEvaluator nodeEvaluator;
    @Shadow @Final private int maxVisitedNodes;

    @Unique private Handle nephritis$handle;

    @Inject(
        method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$findPath(
        PathNavigationRegion region, Mob mob, Set<BlockPos> targets, float maxRange, int reach, float multiplier,
        CallbackInfoReturnable<Path> cir
    ) {
        if (JpsPathEngine.isShadow()) return;
        Handle handle = nephritis$handle;
        if (handle == null) nephritis$handle = handle = new Handle();
        Path path = JpsPathEngine.find(handle, nodeEvaluator, maxVisitedNodes, region, mob, targets, maxRange, reach, multiplier);
        if (path == JpsPathEngine.DECLINED) return;
        if (JpsPathEngine.isComparing()) nephritis$compare(path, region, mob, targets, maxRange, reach, multiplier);
        cir.setReturnValue(path);
    }

    @Unique
    private void nephritis$compare(
        Path mine, PathNavigationRegion region, Mob mob, Set<BlockPos> targets, float maxRange, int reach, float multiplier
    ) {
        long mineNanos = JpsPathEngine.lastNanos();
        Path vanilla = null;
        long start = System.nanoTime();
        JpsPathEngine.beginShadow();
        try {
            vanilla = ((PathFinder) (Object) this).findPath(region, mob, targets, maxRange, reach, multiplier);
        } catch (RuntimeException ignored) {

        } finally {
            JpsPathEngine.endShadow();
        }
        JpsPathEngine.recordComparison(mine, vanilla, mineNanos, System.nanoTime() - start);
    }
}
