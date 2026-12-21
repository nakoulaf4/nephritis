package me.nakoulaf4.nephritis.mixin.network;

import io.netty.buffer.ByteBuf;
import me.nakoulaf4.nephritis.network.WireIntegers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

//? if <1.21 {
import net.minecraft.network.FriendlyByteBuf;

@Mixin(FriendlyByteBuf.class)
public abstract class IntegerMixin {
    @Inject(method = "writeVarInt", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$write(int value, CallbackInfoReturnable<FriendlyByteBuf> cir) {
        FriendlyByteBuf buf = (FriendlyByteBuf) (Object) this;
        WireIntegers.write(buf, value);
        cir.setReturnValue(buf);
    }

    @Inject(method = "getVarIntSize", at = @At("HEAD"), cancellable = true, require = 0)
//? } else {
/*@Mixin(net.minecraft.network.VarInt.class)
public abstract class IntegerMixin {
    @Inject(method = "write", at = @At("HEAD"), cancellable = true, require = 0)
    private static void nephritis$write(ByteBuf buf, int value, CallbackInfoReturnable<ByteBuf> cir) {
        WireIntegers.write(buf, value);
        cir.setReturnValue(buf);
    }

    @Inject(method = "getByteSize", at = @At("HEAD"), cancellable = true, require = 0)
*///? }
    private static void nephritis$size(int value, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(WireIntegers.size(value));
    }
}
