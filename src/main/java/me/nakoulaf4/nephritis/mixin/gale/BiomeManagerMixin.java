package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.BiomeMathFast;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeManager.class)
public abstract class BiomeManagerMixin {
    @Shadow @Final private BiomeManager.NoiseBiomeSource noiseBiomeSource;
    @Shadow @Final private long biomeZoomSeed;

    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void nephritis$getBiomeFast(BlockPos pos, CallbackInfoReturnable<Holder<Biome>> cir) {
        if (!GaleOptimizations.isEnabled()) return;
        cir.setReturnValue(BiomeMathFast.getBiomeUnrolled(this.noiseBiomeSource, this.biomeZoomSeed, pos));
    }
}
