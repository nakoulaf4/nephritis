package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(LivingEntity.class)
public abstract class LivingEntityEffectsMixin {
    @Shadow @Final private Map<?, ?> activeEffects;
    @Shadow private boolean effectsDirty;

    @Inject(method = "tickEffects()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$skipEmptyEffects(CallbackInfo ci) {
        if (GaleOptimizations.isEnabled() && this.activeEffects.isEmpty() && !this.effectsDirty) {
            GaleOptimizations.EMPTY_EFFECTS_SKIPS.incrementAndGet();
            ci.cancel();
        }
    }
}
