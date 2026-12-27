package me.nakoulaf4.nephritis.mixin;

import net.minecraft.util.CrudeIncrementalIntIdentityHashBiMap;
import net.minecraft.world.level.chunk.HashMapPalette;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(HashMapPalette.class)
public interface HashMapPaletteAccessor<T> {
    @Accessor("values") CrudeIncrementalIntIdentityHashBiMap<T> nephritis$values();
}
