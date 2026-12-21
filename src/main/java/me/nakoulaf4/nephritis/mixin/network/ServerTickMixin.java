package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.TickWindow;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public abstract class ServerTickMixin {
    @Inject(method = "tickServer", at = @At("HEAD"), require = 0)
    private void nephritis$beginNetworkTick(CallbackInfo ci) {
        TickWindow.begin();
    }

    @Inject(method = "tickServer", at = @At("RETURN"), require = 0)
    private void nephritis$endNetworkTick(CallbackInfo ci) {
        TickWindow.end();
    }
}
