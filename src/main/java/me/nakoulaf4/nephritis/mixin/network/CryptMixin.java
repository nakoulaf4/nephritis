package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.CipherStream;
import net.minecraft.util.Crypt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.crypto.Cipher;
import java.security.Key;

@Mixin(Crypt.class)
public abstract class CryptMixin {
    @Inject(method = "getCipher", at = @At("RETURN"), require = 0)
    private static void nephritis$rememberKey(int mode, Key key, CallbackInfoReturnable<Cipher> cir) {
        CipherStream.remember(cir.getReturnValue(), key);
    }
}
