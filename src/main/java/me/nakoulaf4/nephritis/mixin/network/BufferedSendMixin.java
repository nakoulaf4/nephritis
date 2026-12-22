package me.nakoulaf4.nephritis.mixin.network;

import io.netty.channel.EventLoop;
import me.nakoulaf4.nephritis.network.BufferedWrites;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

//? if >=1.21.8 {
/*import io.netty.channel.ChannelFutureListener;
*///? } else {
import net.minecraft.network.PacketSendListener;
//? }

// Allow higher-priority substitutions to take ownership of the submit call.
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

    @Redirect(method = "sendPacket", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lio/netty/channel/EventLoop;execute(Ljava/lang/Runnable;)V"))
    private void nephritis$submit(EventLoop loop, Runnable task, Packet<?> packet,
                                  //? if >=1.21.8 {
                                  /*ChannelFutureListener listener, boolean flush) {
                                  *///? } else {
                                  PacketSendListener listener, boolean flush) {
                                  //? }
        BufferedWrites writes = nephritis$writes;
        if (!flush && listener == null && writes != null && packet != null) {
            Class<?> type = packet.getClass();
            if ((type == ClientboundMoveEntityPacket.Pos.class || type == ClientboundMoveEntityPacket.Rot.class
                    || type == ClientboundMoveEntityPacket.PosRot.class || type == ClientboundRotateHeadPacket.class
                    || type == ClientboundSetEntityMotionPacket.class) && writes.submit(loop, task)) return;
        }
        loop.execute(task);
    }
}
