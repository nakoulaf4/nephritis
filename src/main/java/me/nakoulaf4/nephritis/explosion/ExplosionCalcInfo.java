package me.nakoulaf4.nephritis.explosion;

import me.nakoulaf4.nephritis.mixin.explosion.EntityBasedCalcAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
//? if >=1.21 {
/*import me.nakoulaf4.nephritis.mixin.explosion.PrimedTntAccessor;
import net.minecraft.world.level.SimpleExplosionDamageCalculator;
*///? }

import java.lang.reflect.Method;
import java.util.Arrays;

public final class ExplosionCalcInfo {
    public final boolean applicable, callShould, airShortcut;
    private final boolean directCapable;
    public final String kind;

    private ExplosionCalcInfo(boolean applicable, boolean callShould, boolean airShortcut, boolean directCapable, String kind) {
        this.applicable = applicable;
        this.callShould = callShould;
        this.airShortcut = airShortcut;
        this.directCapable = directCapable;
        this.kind = kind;
    }

    public boolean directResistance() {
        return directCapable && ExplosionOptimizer.directResistance && ExplosionMixinProbe.directResistanceAllowed();
    }

    private static final ExplosionCalcInfo BASE = new ExplosionCalcInfo(true, false, true, true, "base");
    private static final ExplosionCalcInfo PORTAL = new ExplosionCalcInfo(true, true, true, false, "portal-tnt");
    private static final ExplosionCalcInfo SIMPLE = new ExplosionCalcInfo(true, true, false, false, "simple");
    private static final ExplosionCalcInfo OTHER = new ExplosionCalcInfo(false, true, false, false, "other");
    private static final ExplosionCalcInfo[][] ENTITY = {
        { new ExplosionCalcInfo(true, false, true, true, "entity"), new ExplosionCalcInfo(true, false, true, false, "entity+res") },
        { new ExplosionCalcInfo(true, true, true, true, "entity+should"), new ExplosionCalcInfo(true, true, true, false, "entity+should+res") }
    };

    private static final Class<?>[] SHOULD_PARAMS = { Explosion.class, BlockGetter.class, BlockPos.class, BlockState.class, float.class };
    private static final Class<?>[] RES_PARAMS = { Explosion.class, BlockGetter.class, BlockPos.class, BlockState.class, FluidState.class, float.class };

    private static ClassValue<Boolean> overrides(Class<?> ret, Class<?>[] params) {
        return new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> c) {
                for (Class<?> k = c; k != null && k != Entity.class && k != Object.class; k = k.getSuperclass()) {
                    for (Method m : k.getDeclaredMethods()) {
                        if (m.getReturnType() == ret && Arrays.equals(m.getParameterTypes(), params)) return true;
                    }
                }
                return false;
            }
        };
    }

    private static final ClassValue<Boolean> OVERRIDES_SHOULD = overrides(boolean.class, SHOULD_PARAMS);
    private static final ClassValue<Boolean> OVERRIDES_RES = overrides(float.class, RES_PARAMS);

    public static ExplosionCalcInfo of(ExplosionDamageCalculator calc) {
        Class<?> c = calc.getClass();
        if (c == ExplosionDamageCalculator.class) return BASE;
        if (c == EntityBasedExplosionDamageCalculator.class) {
            Class<?> src = ((EntityBasedCalcAccessor) calc).nephritis$getSource().getClass();
            return ENTITY[OVERRIDES_SHOULD.get(src) ? 1 : 0][OVERRIDES_RES.get(src) ? 1 : 0];
        }
        //? if >=1.21 {
        /*if (calc == PrimedTntAccessor.nephritis$portalCalculator()) return PORTAL;
        if (c == SimpleExplosionDamageCalculator.class) return SIMPLE;
        *///? }
        return OTHER;
    }
}
