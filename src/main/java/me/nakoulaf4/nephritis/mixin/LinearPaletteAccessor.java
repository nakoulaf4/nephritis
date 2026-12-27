package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.chunk.LinearPalette;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LinearPalette.class)
public interface LinearPaletteAccessor<T> {
    @Accessor("values") T[] nephritis$values();
}
