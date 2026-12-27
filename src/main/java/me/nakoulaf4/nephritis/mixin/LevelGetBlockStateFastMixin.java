package me.nakoulaf4.nephritis.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Level.class, priority = 900)
public abstract class LevelGetBlockStateFastMixin {
    @Inject(
        method = "getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastLevelGetBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        Level self = (Level) (Object) this;
        if (!(self instanceof ServerLevel sl) || sl.isDebug()) return;
        int y = pos.getY();
        if (sl.isOutsideBuildHeight(y)) {
            cir.setReturnValue(Blocks.VOID_AIR.defaultBlockState());
            return;
        }
        int x = pos.getX();
        int z = pos.getZ();
        LevelChunk chunk = sl.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return;
        int sIdx = chunk.getSectionIndex(y);
        LevelChunkSection[] secs = chunk.getSections();
        if (sIdx >= 0 && sIdx < secs.length) {
            LevelChunkSection sec = secs[sIdx];
            if (sec != null && !sec.hasOnlyAir()) {
                cir.setReturnValue(sec.getBlockState(x & 15, y & 15, z & 15));
                return;
            }
        }
        cir.setReturnValue(Blocks.AIR.defaultBlockState());
    }
}
