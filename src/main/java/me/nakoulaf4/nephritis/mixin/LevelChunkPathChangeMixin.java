package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class LevelChunkPathChangeMixin {
    //? if >=1.21.11 {
    /*@Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN")
    )
    private void nephritis$pathChanged(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> cir) {
    *///? } else {
    @Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN")
    )
    private void nephritis$pathChanged(BlockPos pos, BlockState state, boolean moved, CallbackInfoReturnable<BlockState> cir) {
    //? }
        if (cir.getReturnValue() == null) return;
        Level level = ((LevelChunk) (Object) this).getLevel();
        if (!level.isClientSide()) {
            ((ChangeLogHolder) level).nephritis$pathChangeLog().block(pos.getX(), pos.getY(), pos.getZ());
        }
    }
}
