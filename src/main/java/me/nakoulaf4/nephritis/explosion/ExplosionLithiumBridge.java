package me.nakoulaf4.nephritis.explosion;

//? if <1.21.4 {
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.nakoulaf4.nephritis.mixin.explosion.ExplosionAccessor;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Explosion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

public final class ExplosionLithiumBridge {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisExplosion");
    private static volatile String lithiumMethodName;
    private static volatile MethodHandle lithiumFallback;
    private static volatile boolean fallbackResolved;

    private static final class BridgeState {
        LongOpenHashSet lastTouched;
        boolean handled;
    }

    private static final ThreadLocal<BridgeState> STATE = ThreadLocal.withInitial(BridgeState::new);

    private ExplosionLithiumBridge() {}

    public static void setLithiumMethodName(String name) {
        lithiumMethodName = name;
        LOG.debug("ExplosionLithiumBridge wired into Lithium Explosion#{} (OptiTNT RayEngine active alongside Lithium)", name);
    }

    public static boolean isWired() {
        return lithiumMethodName != null;
    }

    public static void clearCache() {
        STATE.remove();
    }

    public static void performRayCast(Explosion ex, RandomSource rnd, double vecX, double vecY, double vecZ,
                                      LongOpenHashSet touched) {
        final BridgeState st = STATE.get();
        final boolean lastRay = vecX == 1.0 && vecY == 1.0 && vecZ == 1.0;
        if (st.lastTouched == touched) {
            if (lastRay) st.lastTouched = null;
            if (st.handled) return;
            invokeLithiumFallback(ex, rnd, vecX, vecY, vecZ, touched);
            return;
        }

        boolean fast = false;
        if (ExplosionOptimizer.mode() == ExplosionOptimizer.Mode.FAST) {
            ExplosionAccessor a = (ExplosionAccessor) (Object) ex;
            ExplosionCalcInfo info = ExplosionCalcInfo.of(a.nephritis$calc());
            double reach = ExplosionRayEngine.reach(a.nephritis$radius());
            if (info.applicable
                && !a.nephritis$level().isClientSide()
                && Float.isFinite(a.nephritis$radius())
                && Math.abs(a.nephritis$x()) + reach < 29_999_000.0
                && Math.abs(a.nephritis$z()) + reach < 29_999_000.0) {
                fast = true;
                st.lastTouched = touched;
                st.handled = true;
                try {
                    ExplosionRayEngine.computePacked(
                        ex, a.nephritis$level(), a.nephritis$calc(), info,
                        a.nephritis$x(), a.nephritis$y(), a.nephritis$z(), a.nephritis$radius(),
                        rnd, touched
                    );
                } finally {
                    st.lastTouched = lastRay ? null : touched;
                    st.handled = true;
                }
            }
        }

        if (!fast) {
            st.lastTouched = lastRay ? null : touched;
            st.handled = false;
            invokeLithiumFallback(ex, rnd, vecX, vecY, vecZ, touched);
        }
    }

    private static void invokeLithiumFallback(Explosion ex, RandomSource rnd, double vecX, double vecY, double vecZ,
                                              LongOpenHashSet touched) {
        MethodHandle mh = resolveFallback();
        if (mh != null) {
            try {
                mh.invoke(ex, rnd, vecX, vecY, vecZ, touched);
            } catch (Throwable t) {
                LOG.error("ExplosionLithiumBridge fallback failed", t);
            }
        }
    }

    private static MethodHandle resolveFallback() {
        if (fallbackResolved) return lithiumFallback;
        synchronized (ExplosionLithiumBridge.class) {
            if (fallbackResolved) return lithiumFallback;
            String name = lithiumMethodName;
            if (name != null) {
                try {
                    Method m = Explosion.class.getDeclaredMethod(
                        name, RandomSource.class, double.class, double.class, double.class, LongOpenHashSet.class
                    );
                    m.setAccessible(true);
                    lithiumFallback = MethodHandles.lookup().unreflect(m);
                } catch (Throwable t) {
                    LOG.error("Failed to resolve Lithium Explosion#{} fallback", name, t);
                }
            }
            fallbackResolved = true;
            return lithiumFallback;
        }
    }
}
//? } else {
/*public final class ExplosionLithiumBridge {
    private ExplosionLithiumBridge() {}
    public static void setLithiumMethodName(String name) {}
    public static boolean isWired() { return false; }
    public static void clearCache() {}
}
*///? }
