package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.entity.EntitySectionCacheAccess;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Entity.class)
public abstract class EntitySpeedFactorMixin {
    @Shadow
    protected abstract float getBlockSpeedFactor();

    @Redirect(
        method = "move",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getBlockSpeedFactor()F"
        )
    )
    private float nephritis$skipStationarySpeedFactor(Entity self) {
        if (GaleOptimizations.isEnabled()) {
            Vec3 dm = self.getDeltaMovement();
            if (dm.x >= -1.0E-6D && dm.x <= 1.0E-6D && dm.z >= -1.0E-6D && dm.z <= 1.0E-6D) {
                GaleOptimizations.SPEED_FACTOR_SKIPS++;
                return 1.0F;
            }
        }
        if (self instanceof EntitySectionCacheAccess home && home.nephritis$isHomeUnitSpeedFactor()) {
            return 1.0F;
        }
        return this.getBlockSpeedFactor();
    }
}
