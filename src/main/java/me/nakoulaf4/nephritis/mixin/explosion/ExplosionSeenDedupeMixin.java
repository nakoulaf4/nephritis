package me.nakoulaf4.nephritis.mixin.explosion;

//? if >=1.21 && <1.21.4 {
/*import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.explosion.ExplosionSeenCache;
import me.nakoulaf4.nephritis.explosion.ExplosionStats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Explosion.class)
public abstract class ExplosionSeenDedupeMixin {
    @Redirect(
        method = "explode",
        require = 1,
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"
        )
    )
    private boolean nephritis$hurt(Entity entity, DamageSource src, float amount) {
        boolean r = entity.hurt(src, amount);
        ExplosionSeenCache.afterHurt((Explosion) (Object) this, entity);
        return r;
    }

    @Redirect(
        method = "explode",
        require = 1,
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Explosion;getSeenPercent(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)F"
        )
    )
    private float nephritis$knockbackSeen(Vec3 center, Entity entity) {
        ExplosionOptimizer.Mode m = ExplosionOptimizer.mode();
        if (!ExplosionOptimizer.seenCache || m == ExplosionOptimizer.Mode.VANILLA) {
            ExplosionSeenCache.clear();
            return Explosion.getSeenPercent(center, entity);
        }
        float cached = ExplosionSeenCache.take((Explosion) (Object) this, entity, center);
        if (cached != cached) return Explosion.getSeenPercent(center, entity);
        if (m == ExplosionOptimizer.Mode.VERIFY) {
            float real = Explosion.getSeenPercent(center, entity);
            ExplosionStats.verifySeen(cached, real, "dedupe", entity);
            return real;
        }
        return cached;
    }
}
*///? } else {
public abstract class ExplosionSeenDedupeMixin {
}
//? }
