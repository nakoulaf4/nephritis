package me.nakoulaf4.nephritis.mixin;

import net.minecraft.util.SimpleBitStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SimpleBitStorage.class)
public interface SimpleBitStorageAccessor {
    @Accessor("data") long[] nephritis$data();
    @Accessor("bits") int nephritis$bits();
    @Accessor("mask") long nephritis$mask();
    @Accessor("valuesPerLong") int nephritis$valuesPerLong();
    @Accessor("divideMul") int nephritis$divideMul();
    @Accessor("divideAdd") int nephritis$divideAdd();
    @Accessor("divideShift") int nephritis$divideShift();
}
