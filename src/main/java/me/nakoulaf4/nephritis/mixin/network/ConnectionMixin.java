package me.nakoulaf4.nephritis.mixin.network;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import me.nakoulaf4.nephritis.network.BufferedWrites;
import me.nakoulaf4.nephritis.network.NetworkEndpoint;
import me.nakoulaf4.nephritis.network.NetworkEventLoops;
import me.nakoulaf4.nephritis.network.NetworkPipeline;
import me.nakoulaf4.nephritis.network.ParticleFilter;
import me.nakoulaf4.nephritis.network.TickWindow;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class ConnectionMixin implements NetworkEndpoint, ParticleFilter.Holder {
    @Shadow private Channel channel;
    @Shadow public abstract PacketFlow getReceiving();
    @Unique private volatile TickWindow nephritis$window;
    @Unique private final ParticleFilter.BackpressureState nephritis$backpressure = new ParticleFilter.BackpressureState();

    @Override public Channel nephritis$channel() { return channel; }
    @Override public ParticleFilter.BackpressureState nephritis$backpressure() { return nephritis$backpressure; }

    @Inject(method = "channelActive", at = @At("RETURN"), require = 0)
    private void nephritis$activate(ChannelHandlerContext ctx, CallbackInfo ci) {
        if (getReceiving() == PacketFlow.SERVERBOUND) nephritis$window = NetworkPipeline.activate(ctx);
    }

    @Inject(method = "channelInactive", at = @At("HEAD"), require = 0)
    private void nephritis$deactivate(ChannelHandlerContext ctx, CallbackInfo ci) {
        if (getReceiving() == PacketFlow.SERVERBOUND) {
            if (this instanceof BufferedWrites.Owner owner) owner.nephritis$install(null);
            NetworkEventLoops.onChannelInactive(ctx.channel().eventLoop());
            nephritis$backpressure.reset();
        }
    }

    @Inject(method = "sendPacket", at = @At("HEAD"), require = 0)
    private void nephritis$beforeSend(CallbackInfo ci) {
        TickWindow window = nephritis$window;
        if (window != null) window.beforeSend();
    }
}
