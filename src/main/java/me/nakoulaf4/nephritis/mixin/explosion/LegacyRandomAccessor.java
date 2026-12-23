package me.nakoulaf4.nephritis.mixin.explosion;

import net.minecraft.world.level.levelgen.LegacyRandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.atomic.AtomicLong;

@Mixin(LegacyRandomSource.class)
public interface LegacyRandomAccessor {
    @Accessor("seed")
    AtomicLong nephritis$seed();
}
