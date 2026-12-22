package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.BlockCoalescer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? if >=1.21.8 {
/*import io.netty.channel.ChannelFutureListener;
*///? } else {
import net.minecraft.network.PacketSendListener;
//? }

//? if <1.21 {
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class BlockCoalesceMixin implements BlockCoalescer.Owner {
    @Shadow @Final private MinecraftServer server;
    @Shadow public ServerPlayer player;
    @Shadow public abstract void send(Packet<?> packet);

    @Unique private final BlockCoalescer nephritis$coalescer =
        new BlockCoalescer(NephritisMixinPlugin.network().blockCoalesceThreshold());

    @Override
    public void nephritis$drainCoalescedBlocks() {
        if (!nephritis$coalescer.isEmpty()) {
            nephritis$coalescer.drain(player, this::send);
        }
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$coalesceSend(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        if (nephritis$coalescer.isDraining() || packet == null || !server.isSameThread()) return;
        if (listener == null && nephritis$coalescer.offer(player, packet)) {
            ci.cancel();
            return;
        }
        nephritis$drainCoalescedBlocks();
    }

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void nephritis$drainOnTick(CallbackInfo ci) {
        nephritis$drainCoalescedBlocks();
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"), require = 0)
    private void nephritis$drainOnDisconnect(CallbackInfo ci) {
        nephritis$drainCoalescedBlocks();
    }
}
//? } else {
/*@Mixin(net.minecraft.server.network.ServerCommonPacketListenerImpl.class)
public abstract class BlockCoalesceMixin implements BlockCoalescer.Owner {
    @Shadow @Final protected MinecraftServer server;
    @Shadow public abstract void send(Packet<?> packet);

    @Unique private final BlockCoalescer nephritis$coalescer =
        new BlockCoalescer(NephritisMixinPlugin.network().blockCoalesceThreshold());

    @Unique
    private ServerPlayer nephritis$player() {
        return (Object) this instanceof ServerGamePacketListenerImpl game ? game.player : null;
    }

    @Override
    public void nephritis$drainCoalescedBlocks() {
        if (!nephritis$coalescer.isEmpty()) {
            nephritis$coalescer.drain(nephritis$player(), this::send);
        }
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;"
        //? if >=1.21.8 {
        + "Lio/netty/channel/ChannelFutureListener;)V",
        //? } else {
        + "Lnet/minecraft/network/PacketSendListener;)V",
        //? }
        at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$coalesceSend(Packet<?> packet,
                                        //? if >=1.21.8 {
                                        ChannelFutureListener listener,
                                        //? } else {
                                        PacketSendListener listener,
                                        //? }
                                        CallbackInfo ci) {
        if (nephritis$coalescer.isDraining() || packet == null || !server.isSameThread()) return;
        ServerPlayer player = nephritis$player();
        if (player == null) return;
        if (listener == null && !packet.isTerminal() && nephritis$coalescer.offer(player, packet)) {
            ci.cancel();
            return;
        }
        nephritis$drainCoalescedBlocks();
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void nephritis$drainOnClose(CallbackInfo ci) {
        nephritis$drainCoalescedBlocks();
    }
}
*///? }
