package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21.1 {
/*import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
*///? } else {
import net.minecraft.world.level.pathfinder.BlockPathTypes;
//? }
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorFastMixin {
    //? if >=1.21.1 {
    /*@Unique
    private static final boolean NEPHRITIS_LITHIUM_ACTIVE = NephritisMixinPlugin.isLithiumCompatActive();

    @Inject(
        method = "checkNeighbourBlocks(Lnet/minecraft/world/level/pathfinder/PathfindingContext;IIILnet/minecraft/world/level/pathfinder/PathType;)Lnet/minecraft/world/level/pathfinder/PathType;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void nephritis$skipCleanNeighbourCheck(
        PathfindingContext context, int x, int y, int z, PathType type, CallbackInfoReturnable<PathType> cir
    ) {
        if (context != null && PathTypeFastAccess.areaHasNoNeighborModifiers(context.level(), x, y, z)) {
            cir.setReturnValue(type);
        }
    }

    @Inject(
        method = "getPathTypeFromState(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/pathfinder/PathType;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void nephritis$fastCachedPathTypeHead(
        BlockGetter level, BlockPos pos, CallbackInfoReturnable<PathType> cir
    ) {
        if (NEPHRITIS_LITHIUM_ACTIVE) return;
        BlockState state = level.getBlockState(pos);
        if (state instanceof PathTypeFastAccess.BlockStatePathTypeAccess acc) {
            int epoch = PathTypeFastAccess.tagEpoch();
            byte cached = acc.nephritis$getCachedPathType(epoch);
            if (cached > 0) {
                cir.setReturnValue(PathTypeFastAccess.PATH_TYPES[cached - 1]);
                return;
            }
            if (cached == 0) {
                if (PathTypeFastAccess.isVanillaStaticPathBlock(state)) {
                    PathTypeFastAccess.setPendingState(state);
                } else {
                    acc.nephritis$setCachedPathType(epoch, (byte) -1);
                }
            }
        }
    }

    @Inject(
        method = "getPathTypeFromState(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/pathfinder/PathType;",
        at = @At("RETURN")
    )
    private static void nephritis$fastCachedPathTypeReturn(
        BlockGetter level, BlockPos pos, CallbackInfoReturnable<PathType> cir
    ) {
        if (NEPHRITIS_LITHIUM_ACTIVE) return;
        BlockState pending = PathTypeFastAccess.takePendingState();
        if (pending == null) return;
        PathType result = cir.getReturnValue();
        if (result != null && pending instanceof PathTypeFastAccess.BlockStatePathTypeAccess acc) {
            acc.nephritis$setCachedPathType(PathTypeFastAccess.tagEpoch(), (byte) (result.ordinal() + 1));
        }
    }
    *///? } else {
    @Inject(
        method = "checkNeighbourBlocks(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos$MutableBlockPos;Lnet/minecraft/world/level/pathfinder/BlockPathTypes;)Lnet/minecraft/world/level/pathfinder/BlockPathTypes;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void nephritis$skipCleanNeighbourCheck(
        BlockGetter level, BlockPos.MutableBlockPos pos, BlockPathTypes type, CallbackInfoReturnable<BlockPathTypes> cir
    ) {
        if (level != null && pos != null && PathTypeFastAccess.areaHasNoNeighborModifiers(level, pos.getX(), pos.getY(), pos.getZ())) {
            cir.setReturnValue(type);
        }
    }
    //? }
}
