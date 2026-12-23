package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.monster.EnderMan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderMan.class)
public abstract class EnderManTeleportMixin {
    @Inject(method = "teleport(DDD)Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$noSyncChunkLoadTeleport(double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (!GaleOptimizations.isEnabled()) return;
        EnderMan self = (EnderMan) (Object) this;
        if (self.level() instanceof ServerLevel sl) {
            if (sl.getChunkSource().getChunkNow(Mth.floor(x) >> 4, Mth.floor(z) >> 4) == null) {
                GaleOptimizations.ENDERMAN_CHUNK_GUARDS.incrementAndGet();
                cir.setReturnValue(false);
            }
        }
    }
}
