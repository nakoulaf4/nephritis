package me.nakoulaf4.nephritis.mixin.explosion;

import me.nakoulaf4.nephritis.explosion.ExplosionSeenCache;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class ExplosionChunkEpochMixin {
    //? if >=1.21.5 {
    /*@Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD")
    )
    private void nephritis$explosionEpoch(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> cir) {
    *///? } else {
    @Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD")
    )
    private void nephritis$explosionEpoch(BlockPos pos, BlockState state, boolean moved, CallbackInfoReturnable<BlockState> cir) {
    //? }
        ExplosionSeenCache.bumpBlockEpoch();
    }
}
