package me.nakoulaf4.nephritis.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSkyLightSources.class)
public abstract class ChunkSkyLightSourcesMixin {
    @Shadow @Final private int minY;
    @Shadow @Final private BlockPos.MutableBlockPos mutablePos1;
    @Shadow @Final private BlockPos.MutableBlockPos mutablePos2;

    //? if >=1.21.4 {
    /*@Shadow
    private static boolean isEdgeOccluded(BlockState above, BlockState below) {
        throw new AssertionError();
    }
    *///? } else {
    @Shadow
    private static boolean isEdgeOccluded(BlockGetter level, BlockPos pos1, BlockState above, BlockPos pos2, BlockState below) {
        throw new AssertionError();
    }
    //? }

    @Inject(
        method = "findLowestSourceBelow(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)I",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastFindLowestSourceBelow(
        BlockGetter level, BlockPos pos, BlockState startState, CallbackInfoReturnable<Integer> cir
    ) {
        if (!(level instanceof ChunkAccess chunk)) return;
        int x = pos.getX();
        int z = pos.getZ();
        int lx = x & 15;
        int lz = z & 15;
        int y = pos.getY() - 1;
        int minY = this.minY;
        if (y < minY) {
            cir.setReturnValue(minY);
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState above = startState;
        //? if <1.21.4 {
        BlockPos.MutableBlockPos p1 = this.mutablePos1;
        BlockPos.MutableBlockPos p2 = this.mutablePos2;
        p1.set(pos);
        p2.set(x, y, z);
        //? }
        int curSecIdx = Integer.MIN_VALUE;
        LevelChunkSection curSec = null;
        while (y >= minY) {
            int sIdx = chunk.getSectionIndex(y);
            if (sIdx != curSecIdx) {
                curSecIdx = sIdx;
                curSec = (sIdx >= 0 && sIdx < sections.length) ? sections[sIdx] : null;
            }
            if (curSec == null || curSec.hasOnlyAir()) {
                if (above.isAir()) {
                    int nextY = ((y >> 4) << 4) - 1;
                    y = nextY;
                    //? if <1.21.4 {
                    p1.set(x, y + 1, z);
                    p2.set(x, y, z);
                    //? }
                    continue;
                }
                //? if >=1.21.4 {
                /*if (isEdgeOccluded(above, air)) {
                    cir.setReturnValue(y + 1);
                    return;
                }
                *///? } else {
                if (isEdgeOccluded(level, p1, above, p2, air)) {
                    cir.setReturnValue(y + 1);
                    return;
                }
                //? }
                above = air;
                int nextY = ((y >> 4) << 4) - 1;
                y = nextY;
                //? if <1.21.4 {
                p1.set(x, y + 1, z);
                p2.set(x, y, z);
                //? }
                continue;
            }
            BlockState below = curSec.getBlockState(lx, y & 15, lz);
            //? if >=1.21.4 {
            /*if (isEdgeOccluded(above, below)) {
                cir.setReturnValue(y + 1);
                return;
            }
            *///? } else {
            if (isEdgeOccluded(level, p1, above, p2, below)) {
                cir.setReturnValue(y + 1);
                return;
            }
            p1.set(x, y, z);
            p2.set(x, y - 1, z);
            //? }
            above = below;
            y--;
        }
        cir.setReturnValue(minY);
    }
}
