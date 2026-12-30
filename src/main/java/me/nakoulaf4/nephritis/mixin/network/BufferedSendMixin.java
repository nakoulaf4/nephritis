package me.nakoulaf4.nephritis.mixin.network;

import io.netty.channel.EventLoop;
import me.nakoulaf4.nephritis.network.BufferedWrites;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

//? if <1.21 {
// No suspended writes in 1.20.1. The plugin excludes this mixin on that version.
@Mixin(value = Connection.class, priority = 900)
public abstract class BufferedSendMixin implements BufferedWrites.Owner {
    @Unique private volatile BufferedWrites nephritis$writes;

    @Override public void nephritis$install(BufferedWrites writes) {
        nephritis$writes = writes;
    }

    @Override public void nephritis$buffering(boolean active) {
        BufferedWrites writes = nephritis$writes;
        if (writes != null) writes.buffering(active);
    }

    @Override public boolean nephritis$consumeDirty() {
        BufferedWrites writes = nephritis$writes;
        return writes == null || writes.consumeDirty();
    }
}
//? } else {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if >=1.21.8 {
import io.netty.channel.ChannelFutureListener;
//? } else {
import net.minecraft.network.PacketSendListener;
//? }

// Allow higher-priority substitutions (e.g. VMP) to take ownership of the submit call.
@Mixin(value = Connection.class, priority = 900)
public abstract class BufferedSendMixin implements BufferedWrites.Owner {
    @Unique private volatile BufferedWrites nephritis$writes;

    @Override public void nephritis$install(BufferedWrites writes) {
        nephritis$writes = writes;
    }

    @Override public void nephritis$buffering(boolean active) {
        BufferedWrites writes = nephritis$writes;
        if (writes != null) writes.buffering(active);
    }

    @Override public boolean nephritis$consumeDirty() {
        BufferedWrites writes = nephritis$writes;
        return writes == null || writes.consumeDirty();
    }

    @Redirect(method = "sendPacket", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lio/netty/channel/EventLoop;execute(Ljava/lang/Runnable;)V"))
    private void nephritis$submit(EventLoop loop, Runnable task, Packet<?> packet,
                                  //? if >=1.21.8 {
                                  ChannelFutureListener listener, boolean flush) {
                                  //? } else {
                                  PacketSendListener listener, boolean flush) {
                                  //? }
        BufferedWrites writes = nephritis$writes;
        if (writes != null) {
            if (!flush && packet != null && !packet.isTerminal() && writes.submit(loop, task)) {
                return;
            }
            writes.flushPending();
        }
        loop.execute(task);
    }

    @Inject(method = "flushChannel", at = @At("HEAD"), require = 0)
    private void nephritis$flushPendingBeforeChannelFlush(CallbackInfo ci) {
        BufferedWrites writes = nephritis$writes;
        if (writes != null) writes.flushPending();
    }

    @Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"), require = 0)
    private void nephritis$flushPendingBeforeDisconnect(CallbackInfo ci) {
        BufferedWrites writes = nephritis$writes;
        if (writes != null) writes.flushPending();
    }
}
*///? }
