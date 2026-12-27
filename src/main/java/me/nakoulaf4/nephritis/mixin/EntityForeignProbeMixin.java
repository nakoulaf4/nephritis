package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = Entity.class, priority = 2000)
public abstract class EntityForeignProbeMixin {
}
