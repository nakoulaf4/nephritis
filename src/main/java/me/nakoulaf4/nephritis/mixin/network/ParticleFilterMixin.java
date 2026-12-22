package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.NetworkEndpoint;
import me.nakoulaf4.nephritis.network.NetworkOptions;
import me.nakoulaf4.nephritis.network.ParticleFilter;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

//? if >=1.21.4 {
/*import java.util.concurrent.ThreadLocalRandom;
*///? }

@Mixin(ServerLevel.class)
public abstract class ParticleFilterMixin {
    @Unique private static final NetworkOptions nephritis$opts = NephritisMixinPlugin.network();
    @Unique private static final long nephritis$backlogBytes = nephritis$opts.backlogShedKilobytes() * 1024L;

    @Shadow
    private boolean sendParticles(ServerPlayer player, boolean longDistance, double x, double y, double z, Packet<?> packet) {
        throw new AssertionError();
    }

    @Inject(method = "sendParticles(Lnet/minecraft/server/level/ServerPlayer;ZDDDLnet/minecraft/network/protocol/Packet;)Z",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$filterParticle(ServerPlayer player, boolean longDistance, double x, double y, double z,
                                          Packet<?> packet, CallbackInfoReturnable<Boolean> cir) {
        if (!(packet instanceof ClientboundLevelParticlesPacket p) || player == null || player.connection == null) return;

        // 1. Backpressure shedding for backed-up slow connections (opt-in, all MC versions).
        if (nephritis$opts.particleBackpressure() && !p.isOverrideLimiter()
                //? if >=1.21.4 {
                /*&& !p.alwaysShow()
                *///? }
                && player.connection instanceof ListenerAccess access) {
            Connection conn = access.nephritis$connection();
            if (conn instanceof NetworkEndpoint endpoint && conn instanceof ParticleFilter.Holder holder) {
                if (holder.nephritis$backpressure().shouldShed(endpoint.nephritis$channel(), nephritis$backlogBytes, System.nanoTime())) {
                    cir.setReturnValue(false);
                    return;
                }
            }
        }

        // 2. Client ParticleStatus server-side filter (1.21.4+ only; ALL clients untouched).
        //? if >=1.21.4 {
        /*if (nephritis$opts.particleFilter() && !p.alwaysShow()) {
            var info = player.clientInformation();
            if (info != null && info.particleStatus() != null) {
                int action = ParticleFilter.evaluateStatus(info.particleStatus().ordinal(), ThreadLocalRandom.current().nextInt(3));
                if (action == 1) {
                    cir.setReturnValue(false);
                    return;
                }
                if (action == 2) {
                    var upgraded = new ClientboundLevelParticlesPacket(
                        p.getParticle(), p.isOverrideLimiter(), true,
                        p.getX(), p.getY(), p.getZ(),
                        p.getXDist(), p.getYDist(), p.getZDist(),
                        p.getMaxSpeed(), p.getCount());
                    cir.setReturnValue(this.sendParticles(player, longDistance, x, y, z, upgraded));
                }
            }
        }
        *///? }
    }
}
