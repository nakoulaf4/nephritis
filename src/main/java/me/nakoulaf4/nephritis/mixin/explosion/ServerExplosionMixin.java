package me.nakoulaf4.nephritis.mixin.explosion;

//? if >=1.21.4 {
/*import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import me.nakoulaf4.nephritis.explosion.ExplosionCalcInfo;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.explosion.ExplosionRayEngine;
import me.nakoulaf4.nephritis.explosion.ExplosionSeenFast;
import me.nakoulaf4.nephritis.explosion.ExplosionStats;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(value = ServerExplosion.class, priority = 900)
public abstract class ServerExplosionMixin {
    @Unique
    private static final ThreadLocal<Boolean> nephritis$bypassSeen = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Shadow @Final private ServerLevel level;
    @Shadow @Final private Vec3 center;
    @Shadow @Final private Entity source;
    @Shadow @Final private float radius;
    @Shadow @Final private ExplosionDamageCalculator damageCalculator;

    @Unique private boolean nephritis$verifying;
    @Unique private long nephritis$seedStart;
    @Unique private ExplosionCalcInfo nephritis$info;

    @Inject(method = "calculateExplodedPositions", at = @At("HEAD"), cancellable = true)
    private void nephritis$rays(CallbackInfoReturnable<List<BlockPos>> cir) {
        nephritis$verifying = false;
        ExplosionOptimizer.Mode m = ExplosionOptimizer.mode();
        if (m == ExplosionOptimizer.Mode.VANILLA) return;
        ExplosionCalcInfo info = ExplosionCalcInfo.of(damageCalculator);
        double reach = ExplosionRayEngine.reach(radius);
        if (!info.applicable || !Float.isFinite(radius)
            || Math.abs(center.x) + reach >= 29_999_000.0
            || Math.abs(center.z) + reach >= 29_999_000.0) return;
        nephritis$info = info;
        if (m == ExplosionOptimizer.Mode.FAST) {
            Collection<BlockPos> set = ExplosionRayEngine.compute(
                (Explosion) (Object) this, level, damageCalculator, info, true,
                center.x, center.y, center.z, radius, level.getRandom()
            );
            cir.setReturnValue(new ObjectArrayList<>(set));
            return;
        }
        if (level.getRandom() instanceof LegacyRandomAccessor acc) {
            nephritis$seedStart = acc.nephritis$seed().get();
            nephritis$verifying = true;
        }
    }

    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"))
    private void nephritis$verify(CallbackInfoReturnable<List<BlockPos>> cir) {
        if (!nephritis$verifying) return;
        nephritis$verifying = false;
        AtomicLong seed = ((LegacyRandomAccessor) level.getRandom()).nephritis$seed();
        long vanillaEnd = seed.get();
        seed.set(nephritis$seedStart);
        Collection<BlockPos> ours = ExplosionRayEngine.compute(
            (Explosion) (Object) this, level, damageCalculator, nephritis$info, true,
            center.x, center.y, center.z, radius, level.getRandom()
        );
        long oursEnd = seed.get();
        seed.set(vanillaEnd);
        ExplosionStats.verifyExplosion(
            new ArrayList<>(cir.getReturnValue()), new ArrayList<>(ours), vanillaEnd == oursEnd,
            center.x, center.y, center.z, radius, source == null ? "none" : String.valueOf(source.getType())
        );
    }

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
            real = ServerExplosion.getSeenPercent(center, entity);
        } finally {
            nephritis$bypassSeen.set(Boolean.FALSE);
        }
        ExplosionStats.verifySeen(fast, real, "seenFast", entity);
        cir.setReturnValue(real);
    }
}
*///? } else {
public abstract class ServerExplosionMixin {
}
//? }
