package me.nakoulaf4.nephritis.mixin.explosion;

//? if <1.21.4 {
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Explosion.class)
public interface ExplosionAccessor {
    @Accessor("level") Level nephritis$level();
    @Accessor("x") double nephritis$x();
    @Accessor("y") double nephritis$y();
    @Accessor("z") double nephritis$z();
    @Accessor("source") Entity nephritis$source();
    @Accessor("radius") float nephritis$radius();
    @Accessor("damageCalculator") ExplosionDamageCalculator nephritis$calc();
}
//? } else {
/*public interface ExplosionAccessor {
}
*///? }
