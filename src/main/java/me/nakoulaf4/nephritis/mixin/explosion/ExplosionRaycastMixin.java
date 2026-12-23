package me.nakoulaf4.nephritis.mixin.explosion;

//? if <1.21.4 {
import me.nakoulaf4.nephritis.explosion.ExplosionCalcInfo;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.explosion.ExplosionRayEngine;
import me.nakoulaf4.nephritis.explosion.ExplosionStats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(Explosion.class)
public abstract class ExplosionRaycastMixin {
    @Unique private static final int UNDECIDED = 0, VANILLA = 1, FAST = 2, VERIFY = 3;

    @Unique private int nephritis$state;
    @Unique private ExplosionOptimizer.Mode nephritis$mode;
    @Unique private ExplosionCalcInfo nephritis$info;
    @Unique private long nephritis$seedStart;

    @Unique
    private ExplosionAccessor nephritis$acc() {
        return (ExplosionAccessor) (Object) this;
    }

    @Inject(method = "explode", at = @At("HEAD"))
    private void nephritis$head(CallbackInfo ci) {
        nephritis$state = UNDECIDED;
        nephritis$mode = ExplosionOptimizer.mode();
    }

    @ModifyConstant(method = "explode", constant = @Constant(intValue = 16), require = 4, allow = 4)
    private int nephritis$loopBound(int c) {
        if (nephritis$state == UNDECIDED) nephritis$decide();
        return nephritis$state == FAST ? 0 : c;
    }

    @Unique
    private void nephritis$decide() {
        ExplosionOptimizer.Mode m = nephritis$mode;
        ExplosionAccessor a = nephritis$acc();
        ExplosionCalcInfo info = ExplosionCalcInfo.of(a.nephritis$calc());
        nephritis$info = info;
        double reach = ExplosionRayEngine.reach(a.nephritis$radius());
        boolean ok = info.applicable && !a.nephritis$level().isClientSide() && Float.isFinite(a.nephritis$radius())
            && Math.abs(a.nephritis$x()) + reach < 29_999_000.0
            && Math.abs(a.nephritis$z()) + reach < 29_999_000.0;
        if (m == ExplosionOptimizer.Mode.VANILLA || !ok) {
            nephritis$state = VANILLA;
        } else if (m == ExplosionOptimizer.Mode.FAST) {
            nephritis$state = FAST;
        } else if (a.nephritis$level().getRandom() instanceof LegacyRandomAccessor acc) {
            nephritis$state = VERIFY;
            nephritis$seedStart = acc.nephritis$seed().get();
        } else {
            nephritis$state = VANILLA;
        }
    }

    @ModifyArg(
        method = "explode",
        require = 1,
        at = @At(
            value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;addAll(Ljava/util/Collection;)Z",
            remap = false
        )
    )
    private Collection<BlockPos> nephritis$swap(Collection<BlockPos> vanillaSet) {
        ExplosionAccessor a = nephritis$acc();
        if (nephritis$state == FAST) {
            return ExplosionRayEngine.compute(
                (Explosion) (Object) this, a.nephritis$level(), a.nephritis$calc(), nephritis$info, true,
                a.nephritis$x(), a.nephritis$y(), a.nephritis$z(), a.nephritis$radius(), a.nephritis$level().getRandom()
            );
        }
        if (nephritis$state == VERIFY) {
            AtomicLong seed = ((LegacyRandomAccessor) a.nephritis$level().getRandom()).nephritis$seed();
            long vanillaEnd = seed.get();
            seed.set(nephritis$seedStart);
            Collection<BlockPos> ours = ExplosionRayEngine.compute(
                (Explosion) (Object) this, a.nephritis$level(), a.nephritis$calc(), nephritis$info, true,
                a.nephritis$x(), a.nephritis$y(), a.nephritis$z(), a.nephritis$radius(), a.nephritis$level().getRandom()
            );
            long oursEnd = seed.get();
            seed.set(vanillaEnd);
            ExplosionStats.verifyExplosion(
                new ArrayList<>(vanillaSet), new ArrayList<>(ours), vanillaEnd == oursEnd,
                a.nephritis$x(), a.nephritis$y(), a.nephritis$z(), a.nephritis$radius(),
                a.nephritis$source() == null ? "none" : String.valueOf(a.nephritis$source().getType())
            );
        }
        return vanillaSet;
    }
}
//? } else {
/*public abstract class ExplosionRaycastMixin {
}
*///? }
