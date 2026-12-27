package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.chunk.SingleValuePalette;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SingleValuePalette.class)
public interface SingleValuePaletteAccessor<T> {
    @Accessor("value") T nephritis$value();
}
