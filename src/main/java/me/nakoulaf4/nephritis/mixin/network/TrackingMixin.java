package me.nakoulaf4.nephritis.mixin.network;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackingMixin {
    @Shadow @Final private Entity entity;
    @Shadow @Final private int range;
    @Shadow protected abstract int scaledRange(int base);

    // Avoid constructing a recursive passenger stream just to find an empty maximum.
    // Keep the original scaling, view distance, visibility and pairing checks.
    @Inject(method = "getEffectiveRange", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$noPassengers(CallbackInfoReturnable<Integer> cir) {
        if (entity.getClass().getName().startsWith("net.minecraft.") && entity.getPassengers().isEmpty()) {
            cir.setReturnValue(scaledRange(range));
        }
    }
}
