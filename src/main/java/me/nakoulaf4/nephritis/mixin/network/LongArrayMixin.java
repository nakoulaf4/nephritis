package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.WireLongs;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FriendlyByteBuf.class)
public abstract class LongArrayMixin {
    //? if >=1.21.5 {
    /*@Unique private static final boolean nephritis$lengthPrefix = false;

    @Inject(method = "writeFixedSizeLongArray", at = @At("HEAD"), cancellable = true, require = 0)
    *///? } else {
    @Unique private static final boolean nephritis$lengthPrefix = true;

    @Inject(method = "writeLongArray", at = @At("HEAD"), cancellable = true, require = 0)
    //? }
    private void nephritis$writePacked(long[] values, CallbackInfoReturnable<FriendlyByteBuf> cir) {
        FriendlyByteBuf self = (FriendlyByteBuf) (Object) this;
        if (values.length >= 32 && self.getClass() == FriendlyByteBuf.class
                && WireLongs.write(self.unwrap(), values, nephritis$lengthPrefix)) cir.setReturnValue(self);
    }
}
