package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? if >=1.21.4 {
/*import net.minecraft.server.level.ServerLevel;
*///? }

@Mixin(TargetingConditions.class)
public abstract class TargetingConditionsMixin {
    @Shadow private double range;

    //? if >=1.21.4 {
    /*@Inject(
        method = "test(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$rangeFastCheck(ServerLevel level, LivingEntity targeter, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
    *///? } else {
    @Inject(
        method = "test(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$rangeFastCheck(LivingEntity targeter, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
    //? }
        if (!GaleOptimizations.isEnabled() || targeter == null) return;
        double r = this.range;
        if (r > 0.0D) {
            double maxR = Math.max(r, 2.0D);
            if (targeter.distanceToSqr(target) > maxR * maxR) {
                GaleOptimizations.TARGET_RANGE_SKIPS.incrementAndGet();
                cir.setReturnValue(false);
            }
        }
    }
}
