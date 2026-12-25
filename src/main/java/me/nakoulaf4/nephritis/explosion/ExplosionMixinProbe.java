package me.nakoulaf4.nephritis.explosion;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

public final class ExplosionMixinProbe {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisExplosion");
    private static volatile Boolean direct;
    private static volatile Boolean airHit;

    private ExplosionMixinProbe() {}

    public static boolean directResistanceAllowed() {
        Boolean cached = direct;
        if (cached == null) {
            cached = clean("directResistance", ExplosionDamageCalculator.class)
                & clean("directResistance", EntityBasedExplosionDamageCalculator.class)
                & clean("directResistance", Entity.class);
            direct = cached;
            LOG.debug("ExplosionMixinProbe: directResistance allowed = {}", cached);
        }
        return cached;
    }

    public static boolean airHitSkipAllowed() {
        Boolean cached = airHit;
        if (cached == null) {
            cached = clean("airHitSkip", BlockBehaviour.class)
                & clean("airHitSkip", BlockBehaviour.BlockStateBase.class)
                & clean("airHitSkip", BlockState.class);
            airHit = cached;
            LOG.debug("ExplosionMixinProbe: air/collider fast-path allowed = {}", cached);
        }
        return cached;
    }

    public static boolean clean(String what, Class<?> c) {
        try {
            ClassInfo ci = ClassInfo.forName(c.getName().replace('.', '/'));
            if (ci == null) {
                LOG.debug("ExplosionMixinProbe[{}]: no ClassInfo for {} -> disabled", what, c.getName());
                return false;
            }
            for (IMixinInfo m : ci.getAppliedMixins()) {
                if (!"nephritis.mixins.json".equals(m.getConfig().getName())) {
                    LOG.debug("ExplosionMixinProbe[{}]: {} has foreign mixin {} -> disabled", what, c.getName(), m.getName());
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            LOG.debug("ExplosionMixinProbe[{}]: probing {} failed ({}) -> disabled", what, c.getName(), t.toString());
            return false;
        }
    }
}
