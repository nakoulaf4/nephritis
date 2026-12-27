package me.nakoulaf4.nephritis.mixin;

import net.minecraft.util.SimpleBitStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SimpleBitStorage.class)
public abstract class SimpleBitStorageMixin {
    @Redirect(
        method = { "get(I)I", "set(II)V", "getAndSet(II)I" },
        at = @At(value = "INVOKE", target = "Lorg/apache/commons/lang3/Validate;inclusiveBetween(JJJ)V", remap = false)
    )
    private void nephritis$skipBitStorageValidation(long start, long end, long value) {
    }
}
