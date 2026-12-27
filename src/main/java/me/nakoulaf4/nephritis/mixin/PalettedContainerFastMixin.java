package me.nakoulaf4.nephritis.mixin;

import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.SingleValuePalette;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PalettedContainer.class, priority = 900)
public abstract class PalettedContainerFastMixin<T> {
    @Redirect(
        method = "get(I)Ljava/lang/Object;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/BitStorage;get(I)I")
    )
    private int nephritis$fastStorageGet(BitStorage st, int index) {
        if (st instanceof SimpleBitStorage) {
            SimpleBitStorageAccessor sa = (SimpleBitStorageAccessor) st;
            long mul = Integer.toUnsignedLong(sa.nephritis$divideMul());
            long add = Integer.toUnsignedLong(sa.nephritis$divideAdd());
            int cell = (int) ((((long) index * mul + add) >> 32) >> sa.nephritis$divideShift());
            int bitIdx = (index - cell * sa.nephritis$valuesPerLong()) * sa.nephritis$bits();
            return (int) ((sa.nephritis$data()[cell] >>> bitIdx) & sa.nephritis$mask());
        }
        if (st instanceof ZeroBitStorage) {
            return 0;
        }
        return st.get(index);
    }

    @SuppressWarnings("unchecked")
    @Redirect(
        method = "get(I)Ljava/lang/Object;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/Palette;valueFor(I)Ljava/lang/Object;")
    )
    private T nephritis$fastPaletteValueFor(Palette<T> pal, int id) {
        if (pal instanceof LinearPalette<?>) {
            T[] vals = ((LinearPaletteAccessor<T>) pal).nephritis$values();
            if (id >= 0 && id < vals.length) {
                T val = vals[id];
                if (val != null) return val;
            }
        } else if (pal instanceof HashMapPalette<?>) {
            Object[] byId = ((CrudeBiMapAccessor<?>) (Object) ((HashMapPaletteAccessor<T>) pal).nephritis$values()).nephritis$byId();
            if (id >= 0 && id < byId.length) {
                Object val = byId[id];
                if (val != null) return (T) val;
            }
        } else if (pal instanceof SingleValuePalette<?>) {
            T val = ((SingleValuePaletteAccessor<T>) pal).nephritis$value();
            if (val != null) return val;
        }
        return pal.valueFor(id);
    }
}
