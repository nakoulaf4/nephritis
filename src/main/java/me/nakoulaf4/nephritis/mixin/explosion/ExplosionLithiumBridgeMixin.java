package me.nakoulaf4.nephritis.mixin.explosion;

//? if <1.21.4 {
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = Explosion.class, priority = 1500)
public abstract class ExplosionLithiumBridgeMixin {
}
//? } else {
/*public abstract class ExplosionLithiumBridgeMixin {
}
*///? }
