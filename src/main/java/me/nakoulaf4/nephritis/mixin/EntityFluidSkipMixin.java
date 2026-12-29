package me.nakoulaf4.nephritis.mixin;

//? if <26.1 {
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? }
//? if forge {
import net.minecraft.world.level.material.FluidState;
import java.util.function.Predicate;
//? }

//? if <26.1 {
@Mixin(value = Entity.class, priority = 900)
public abstract class EntityFluidSkipMixin {
    @Shadow protected Object2DoubleMap<TagKey<Fluid>> fluidHeight;

    @Inject(
        method = "updateFluidHeightAndDoFluidPushing(Lnet/minecraft/tags/TagKey;D)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$skipVanillaFluidCheck(TagKey<Fluid> fluidTag, double motionScale,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (FluidCheckSkip.canSkip((Entity) (Object) this)) {
            if (!this.fluidHeight.isEmpty()) {
                this.fluidHeight.removeDouble(fluidTag);
            }
            cir.setReturnValue(false);
        }
    }
//? } else {
/*public abstract class EntityFluidSkipMixin {
*///? }
    //? if forge {
    @Inject(
        method = "updateFluidHeightAndDoFluidPushing(Ljava/util/function/Predicate;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void nephritis$skipForgeFluidCheck(Predicate<FluidState> shouldUpdate, CallbackInfo ci) {
        if (FluidCheckSkip.canSkip((Entity) (Object) this)) {
            ci.cancel();
        }
    }
    //? } else if neoforge && <=1.21.8 {
    /*@Inject(
        method = "updateFluidHeightAndDoFluidPushing()V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void nephritis$skipNeoForgeFluidCheck(CallbackInfo ci) {
        if (FluidCheckSkip.canSkip((Entity) (Object) this)) {
            ci.cancel();
        }
    }
    *///? } else if neoforge && >=1.21.10 && <26.1 {
    /*@Inject(
        method = "updateFluidHeightAndDoFluidPushing(Z)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void nephritis$skipNeoForgeFluidCheck12111(boolean checkPhysics, CallbackInfo ci) {
        if (FluidCheckSkip.canSkip((Entity) (Object) this)) {
            ci.cancel();
        }
    }
    *///? }
}
