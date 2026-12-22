package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.BufferedWrites;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? if <1.21 {
// No suspended writes in 1.20.1. The plugin excludes both hooks on that version.
@Mixin(Connection.class)
public abstract class FlushScopeMixin {}
//? } else {
/*@Mixin(net.minecraft.server.network.ServerCommonPacketListenerImpl.class)
public abstract class FlushScopeMixin {
    @Shadow @Final protected Connection connection;

    @Inject(method = "suspendFlushing", at = @At("RETURN"), require = 0)
    private void nephritis$begin(CallbackInfo ci) {
        if (connection instanceof BufferedWrites.Owner owner) owner.nephritis$buffering(true);
    }

    @Inject(method = "resumeFlushing", at = @At("HEAD"), require = 0)
    private void nephritis$end(CallbackInfo ci) {
        if (connection instanceof BufferedWrites.Owner owner) owner.nephritis$buffering(false);
    }
}
*///? }
