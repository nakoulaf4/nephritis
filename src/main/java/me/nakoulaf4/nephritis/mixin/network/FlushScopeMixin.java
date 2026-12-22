package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.BlockCoalescer;
import me.nakoulaf4.nephritis.network.BufferedWrites;
import me.nakoulaf4.nephritis.network.PhaseFlush;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;

//? if <1.21 {
// No suspended writes in 1.20.1. The plugin excludes this mixin on that version.
@Mixin(Connection.class)
public abstract class FlushScopeMixin {}
//? } else {
/*import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if >=1.21.8 {
import io.netty.channel.ChannelFutureListener;
//? } else {
import net.minecraft.network.PacketSendListener;
//? }

@Mixin(net.minecraft.server.network.ServerCommonPacketListenerImpl.class)
public abstract class FlushScopeMixin implements PhaseFlush.Holder {
    @Shadow @Final protected Connection connection;
    @Shadow @Final protected MinecraftServer server;
    @Shadow private volatile boolean suspendFlushingOnServerThread;
    @Shadow public abstract void suspendFlushing();
    @Shadow public abstract void resumeFlushing();

    @Override public boolean nephritis$isSuspended() {
        return suspendFlushingOnServerThread;
    }

    @Override public void nephritis$beginPhaseHold() {
        suspendFlushing();
    }

    @Override public void nephritis$endPhaseHold() {
        if (this instanceof BlockCoalescer.Owner coalescer) coalescer.nephritis$drainCoalescedBlocks();
        if (connection instanceof BufferedWrites.Owner owner && !owner.nephritis$consumeDirty()) {
            suspendFlushingOnServerThread = false;
            owner.nephritis$buffering(false);
            return;
        }
        resumeFlushing();
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;"
        //? if >=1.21.8 {
        + "Lio/netty/channel/ChannelFutureListener;)V",
        //? } else {
        + "Lnet/minecraft/network/PacketSendListener;)V",
        //? }
        at = @At("HEAD"), require = 0)
    private void nephritis$phaseHoldOnSend(Packet<?> packet,
                                           //? if >=1.21.8 {
                                           ChannelFutureListener listener,
                                           //? } else {
                                           PacketSendListener listener,
                                           //? }
                                           CallbackInfo ci) {
        if (packet == null) return;
        if (packet.isTerminal()) {
            if (suspendFlushingOnServerThread && server.isSameThread()) {
                resumeFlushing();
            }
            return;
        }
        if (!suspendFlushingOnServerThread && PhaseFlush.isArmed() && server.isSameThread()) {
            PhaseFlush.holdIfArmed(this);
        }
    }

    @Inject(method = "suspendFlushing", at = @At("RETURN"), require = 0)
    private void nephritis$begin(CallbackInfo ci) {
        if (connection instanceof BufferedWrites.Owner owner) owner.nephritis$buffering(true);
    }

    @Inject(method = "resumeFlushing", at = @At("HEAD"), require = 0)
    private void nephritis$end(CallbackInfo ci) {
        if (this instanceof BlockCoalescer.Owner coalescer) coalescer.nephritis$drainCoalescedBlocks();
        if (connection instanceof BufferedWrites.Owner owner) owner.nephritis$buffering(false);
    }
}
*///? }
