package me.nakoulaf4.nephritis.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class LevelChunkGetBlockMixin {
    @Shadow @Final Level level;

    @Inject(
        method = "getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastGetBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        if (this.level.isDebug()) return;
        ChunkAccess self = (ChunkAccess) (Object) this;
        int y = pos.getY();
        int sIdx = self.getSectionIndex(y);
        LevelChunkSection[] secs = self.getSections();
        if (sIdx >= 0 && sIdx < secs.length) {
            LevelChunkSection sec = secs[sIdx];
            if (sec != null && !sec.hasOnlyAir()) {
                cir.setReturnValue(sec.getBlockState(pos.getX() & 15, y & 15, pos.getZ() & 15));
                return;
            }
        }
        cir.setReturnValue(Blocks.AIR.defaultBlockState());
    }
}
