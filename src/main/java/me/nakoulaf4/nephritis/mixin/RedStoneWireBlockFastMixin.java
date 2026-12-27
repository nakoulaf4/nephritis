package me.nakoulaf4.nephritis.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RedStoneWireBlock.class, priority = 900)
public abstract class RedStoneWireBlockFastMixin {
    @Unique
    private static final ThreadLocal<BlockPos.MutableBlockPos> NEPHRITIS_BELOW_POS =
        ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    @Inject(
        method = "canSurvive(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastCanSurvive(
        BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(level instanceof ServerLevel sl)) return;
        int x = pos.getX();
        int by = pos.getY() - 1;
        int z = pos.getZ();
        LevelChunk chunk = sl.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return;
        int sy = sl.getSectionIndex(by);
        LevelChunkSection[] secs = chunk.getSections();
        if (sy < 0 || sy >= secs.length) {
            cir.setReturnValue(false);
            return;
        }
        LevelChunkSection sec = secs[sy];
        if (sec == null || sec.hasOnlyAir()) {
            cir.setReturnValue(false);
            return;
        }
        BlockState below = sec.getBlockState(x & 15, by & 15, z & 15);
        if (below.isAir()) {
            cir.setReturnValue(false);
            return;
        }
        BlockPos.MutableBlockPos mpos = NEPHRITIS_BELOW_POS.get();
        mpos.set(x, by, z);
        if (below.isFaceSturdy(sl, mpos, Direction.UP) || below.is(Blocks.HOPPER)) {
            cir.setReturnValue(true);
        } else {
            cir.setReturnValue(false);
        }
    }
}
