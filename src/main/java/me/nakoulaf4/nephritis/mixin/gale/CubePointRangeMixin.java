package me.nakoulaf4.nephritis.mixin.gale;

import net.minecraft.world.phys.shapes.CubePointRange;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CubePointRange.class)
public abstract class CubePointRangeMixin {
    @Unique private int nephritis$size;
    @Unique private double nephritis$scale;

    @Inject(method = "<init>(I)V", at = @At("TAIL"))
    private void nephritis$initPrecompute(int parts, CallbackInfo ci) {
        this.nephritis$size = parts + 1;
        this.nephritis$scale = 1.0D / (double) parts;
    }

    @Inject(method = "getDouble(I)D", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastGetDouble(int index, CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue(index * this.nephritis$scale);
    }

    @Inject(method = "size()I", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastSize(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(this.nephritis$size);
    }
}
