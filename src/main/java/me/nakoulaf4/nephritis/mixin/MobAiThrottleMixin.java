package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Mob.class, priority = 900)
public abstract class MobAiThrottleMixin extends LivingEntity {
    protected MobAiThrottleMixin() {
        super(null, null);
    }

    @Inject(method = "serverAiStep()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$throttleDistantAi(CallbackInfo ci) {
        if (DynamicAiThrottle.shouldSkipAi((Mob) (Object) this)) {
            this.noActionTime++;
            ci.cancel();
        }
    }
}
