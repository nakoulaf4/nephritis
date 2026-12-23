package me.nakoulaf4.nephritis.mixin.explosion;

import me.nakoulaf4.nephritis.explosion.ExplosionSeenCache;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Level.class)
public abstract class ExplosionBlockEntityEpochMixin {
    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void nephritis$explosionBeEpoch(CallbackInfo ci) {
        ExplosionSeenCache.bumpBlockEpoch();
    }
}
