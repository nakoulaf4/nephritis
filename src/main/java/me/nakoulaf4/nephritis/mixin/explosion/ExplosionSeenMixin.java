package me.nakoulaf4.nephritis.mixin.explosion;

//? if <1.21.4 {
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.explosion.ExplosionSeenFast;
import me.nakoulaf4.nephritis.explosion.ExplosionStats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Explosion.class, priority = 900)
public abstract class ExplosionSeenMixin {
    @Unique
    private static final ThreadLocal<Boolean> nephritis$bypassSeen = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "getSeenPercent", at = @At("HEAD"), cancellable = true)
    private static void nephritis$seen(Vec3 center, Entity entity, CallbackInfoReturnable<Float> cir) {
        ExplosionOptimizer.Mode m = ExplosionOptimizer.mode();
        if (m == ExplosionOptimizer.Mode.VANILLA || !ExplosionOptimizer.fastSeen || !ExplosionSeenFast.finiteBox(entity)) return;
        if (m == ExplosionOptimizer.Mode.FAST) {
            cir.setReturnValue(ExplosionSeenFast.seenPercent(center, entity));
            return;
        }
        if (Boolean.TRUE.equals(nephritis$bypassSeen.get())) return;
        float fast = ExplosionSeenFast.seenPercent(center, entity);
        nephritis$bypassSeen.set(Boolean.TRUE);
        float real;
        try {
            real = Explosion.getSeenPercent(center, entity);
        } finally {
            nephritis$bypassSeen.set(Boolean.FALSE);
        }
        ExplosionStats.verifySeen(fast, real, "seenFast", entity);
        cir.setReturnValue(real);
    }
}
//? } else {
/*public abstract class ExplosionSeenMixin {
}
*///? }
