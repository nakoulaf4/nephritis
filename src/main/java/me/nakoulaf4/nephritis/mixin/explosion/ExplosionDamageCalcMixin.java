package me.nakoulaf4.nephritis.mixin.explosion;

//? if >=1.21 && <1.21.4 {
/*import me.nakoulaf4.nephritis.explosion.ExplosionSeenCache;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ExplosionDamageCalculator.class)
public abstract class ExplosionDamageCalcMixin {
    @Redirect(
        method = "getEntityDamageAmount",
        require = 1,
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Explosion;getSeenPercent(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)F"
        )
    )
    private float nephritis$stashSeen(Vec3 center, Entity entity, Explosion explosion, Entity sameEntity) {
        float v = Explosion.getSeenPercent(center, entity);
        ExplosionSeenCache.stash(explosion, entity, center, v);
        return v;
    }
}
*///? } else {
public abstract class ExplosionDamageCalcMixin {
}
//? }
