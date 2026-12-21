package me.nakoulaf4.nephritis.mixin.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import me.nakoulaf4.nephritis.network.CipherStream;
import net.minecraft.network.CipherBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.crypto.Cipher;
import java.security.GeneralSecurityException;

@Mixin(CipherBase.class)
public abstract class CipherMixin {
    @Unique private CipherStream nephritis$stream;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void nephritis$attach(Cipher cipher, CallbackInfo ci) {
        nephritis$stream = CipherStream.take(cipher);
    }

    @Inject(method = "encipher", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$encrypt(ByteBuf src, ByteBuf dst, CallbackInfo ci) throws GeneralSecurityException {
        if (nephritis$stream != null) {
            nephritis$stream.update(true, src, dst);
            ci.cancel();
        }
    }

    @Inject(method = "decipher", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$decrypt(ChannelHandlerContext ctx, ByteBuf src, CallbackInfoReturnable<ByteBuf> cir)
            throws GeneralSecurityException {
        if (nephritis$stream == null) return;
        ByteBuf dst = ctx.alloc().directBuffer(src.readableBytes());
        try {
            nephritis$stream.update(false, src, dst);
            cir.setReturnValue(dst);
        } catch (GeneralSecurityException | RuntimeException | Error e) {
            dst.release();
            throw e;
        }
    }
}
