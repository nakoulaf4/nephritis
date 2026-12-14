package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.ticker.BlockEntityTickerGate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelChunk.class, priority = 900)
public abstract class LevelChunkTickerGateMixin {
    @Shadow @Final Level level;

    @Shadow
    private void removeBlockEntityTicker(BlockPos pos) {
        throw new AssertionError();
    }

    @Inject(
        method = "updateBlockEntityTicker(Lnet/minecraft/world/level/block/entity/BlockEntity;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private <T extends BlockEntity> void nephritis$gateTicker(T blockEntity, CallbackInfo ci) {
        if (BlockEntityTickerGate.shouldSuppress(this.level, blockEntity)) {
            this.removeBlockEntityTicker(blockEntity.getBlockPos());
            ci.cancel();
        }
    }
}
