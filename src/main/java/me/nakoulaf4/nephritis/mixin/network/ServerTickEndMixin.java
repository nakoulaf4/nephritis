package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.PhaseFlush;
import me.nakoulaf4.nephritis.network.TickWindow;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Priority 1500 so RETURN runs AFTER Fabric END_SERVER_TICK (priority 1000).
@Mixin(value = MinecraftServer.class, priority = 1500)
public abstract class ServerTickEndMixin {
    @Unique private static final boolean nephritis$tickFlush = NephritisMixinPlugin.network().tickFlush();
    @Unique private static final boolean nephritis$phaseFlush = NephritisMixinPlugin.network().phaseFlush();

    @Inject(method = "tickServer", at = @At("RETURN"), require = 0)
    private void nephritis$endNetworkTick(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.endTickServer();
        if (nephritis$tickFlush) TickWindow.end();
    }
}
