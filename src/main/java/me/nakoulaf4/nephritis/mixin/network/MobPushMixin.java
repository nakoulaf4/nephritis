package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.MobTrafficControl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clean-room opt-in paced push updates for crowded mob pens.
 * Preserves identical server physics in Entity.push(Entity) while avoiding
 * forcing immediate every-tick position broadcasts on routine mob-to-mob shoves.
 */
@Mixin(Entity.class)
public abstract class MobPushMixin {
    //? if >=1.21.11 {
    /*@Shadow public boolean needsSync;
    *///? } else {
    @Shadow public boolean hasImpulse;
    //? }
    @Unique private boolean nephritis$savedSelfImpulse;
    @Unique private boolean nephritis$savedOtherImpulse;
    @Unique private boolean nephritis$pacingPush;

    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), require = 0)
    private void nephritis$beforePush(Entity other, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (MobTrafficControl.shouldPacePush(self, other)) {
            //? if >=1.21.11 {
            /*nephritis$savedSelfImpulse = this.needsSync;
            nephritis$savedOtherImpulse = other.needsSync;
            *///? } else {
            nephritis$savedSelfImpulse = this.hasImpulse;
            nephritis$savedOtherImpulse = other.hasImpulse;
            //? }
            nephritis$pacingPush = true;
        } else {
            nephritis$pacingPush = false;
        }
    }

    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("RETURN"), require = 0)
    private void nephritis$afterPush(Entity other, CallbackInfo ci) {
        if (nephritis$pacingPush) {
            nephritis$pacingPush = false;
            //? if >=1.21.11 {
            /*this.needsSync = nephritis$savedSelfImpulse;
            other.needsSync = nephritis$savedOtherImpulse;
            *///? } else {
            this.hasImpulse = nephritis$savedSelfImpulse;
            other.hasImpulse = nephritis$savedOtherImpulse;
            //? }
        }
    }
}
