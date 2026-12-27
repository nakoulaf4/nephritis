package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FluidState.class)
public abstract class FluidStateMixin {
    @Unique
    private volatile byte nephritis$emptyState;

    @Unique
    private volatile byte nephritis$sourceState;

    @Unique
    private volatile byte nephritis$amount = -1;

    @Unique
    private volatile float nephritis$ownHeight = -1.0F;

    @Inject(method = "isEmpty()Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$cachedIsEmptyHead(CallbackInfoReturnable<Boolean> cir) {
        byte v = this.nephritis$emptyState;
        if (v != 0) cir.setReturnValue(v == 2);
    }

    @Inject(method = "isEmpty()Z", at = @At("RETURN"))
    private void nephritis$cachedIsEmptyReturn(CallbackInfoReturnable<Boolean> cir) {
        if (this.nephritis$emptyState == 0) {
            this.nephritis$emptyState = cir.getReturnValueZ() ? (byte) 2 : (byte) 1;
        }
    }

    @Inject(method = "isSource()Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$cachedIsSourceHead(CallbackInfoReturnable<Boolean> cir) {
        byte v = this.nephritis$sourceState;
        if (v != 0) cir.setReturnValue(v == 2);
    }

    @Inject(method = "isSource()Z", at = @At("RETURN"))
    private void nephritis$cachedIsSourceReturn(CallbackInfoReturnable<Boolean> cir) {
        if (this.nephritis$sourceState == 0) {
            this.nephritis$sourceState = cir.getReturnValueZ() ? (byte) 2 : (byte) 1;
        }
    }

    @Inject(method = "getAmount()I", at = @At("HEAD"), cancellable = true)
    private void nephritis$cachedAmountHead(CallbackInfoReturnable<Integer> cir) {
        byte v = this.nephritis$amount;
        if (v >= 0) cir.setReturnValue((int) v);
    }

    @Inject(method = "getAmount()I", at = @At("RETURN"))
    private void nephritis$cachedAmountReturn(CallbackInfoReturnable<Integer> cir) {
        if (this.nephritis$amount < 0) {
            int val = cir.getReturnValueI();
            if (val >= 0 && val <= 127) {
                this.nephritis$amount = (byte) val;
            }
        }
    }

    @Inject(method = "getOwnHeight()F", at = @At("HEAD"), cancellable = true)
    private void nephritis$cachedOwnHeightHead(CallbackInfoReturnable<Float> cir) {
        float v = this.nephritis$ownHeight;
        if (v >= 0.0F) cir.setReturnValue(v);
    }

    @Inject(method = "getOwnHeight()F", at = @At("RETURN"))
    private void nephritis$cachedOwnHeightReturn(CallbackInfoReturnable<Float> cir) {
        if (this.nephritis$ownHeight < 0.0F) {
            float val = cir.getReturnValueF();
            if (val >= 0.0F) {
                this.nephritis$ownHeight = val;
            }
        }
    }
}
