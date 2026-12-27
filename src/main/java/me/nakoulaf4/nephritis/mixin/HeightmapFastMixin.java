package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.HeightmapFastAccess;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.function.Predicate;

@Mixin(Heightmap.class)
public abstract class HeightmapFastMixin implements HeightmapFastAccess.Access {
    @Shadow @Final private Predicate<BlockState> isOpaque;
    @Shadow @Final private ChunkAccess chunk;

    @Shadow public abstract int getFirstAvailable(int x, int z);
    @Shadow private void setHeight(int x, int z, int y) {}

    @Override
    public Predicate<BlockState> nephritis$isOpaque() {
        return this.isOpaque;
    }

    @Override
    public void nephritis$setHeight(int x, int z, int y) {
        this.setHeight(x, z, y);
    }

    @Inject(
        method = "primeHeightmaps(Lnet/minecraft/world/level/chunk/ChunkAccess;Ljava/util/Set;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void nephritis$fastPrimeHeightmaps(ChunkAccess chunk, Set<Heightmap.Types> types, CallbackInfo ci) {
        HeightmapFastAccess.primeHeightmapsFast(chunk, types);
        ci.cancel();
    }

    @Inject(
        method = "update(IIILnet/minecraft/world/level/block/state/BlockState;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastUpdateHeightmap(int x, int y, int z, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        int cur = this.getFirstAvailable(x, z);
        if (y <= cur - 2) {
            cir.setReturnValue(false);
            return;
        }
        if (this.isOpaque.test(state)) {
            if (y >= cur) {
                this.setHeight(x, z, y + 1);
                cir.setReturnValue(true);
                return;
            }
            cir.setReturnValue(false);
            return;
        }
        if (cur - 1 == y) {
            //? if >=1.21.4 {
            /*int minY = this.chunk.getMinY();
            *///? } else {
            int minY = this.chunk.getMinBuildHeight();
            //? }
            int nextHeight = HeightmapFastAccess.scanDownward(this.chunk, this.isOpaque, x, y - 1, z, minY);
            this.setHeight(x, z, nextHeight);
            cir.setReturnValue(true);
            return;
        }
        cir.setReturnValue(false);
    }
}
