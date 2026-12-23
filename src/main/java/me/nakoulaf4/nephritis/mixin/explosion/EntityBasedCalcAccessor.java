package me.nakoulaf4.nephritis.mixin.explosion;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EntityBasedExplosionDamageCalculator.class)
public interface EntityBasedCalcAccessor {
    @Accessor("source")
    Entity nephritis$getSource();
}
