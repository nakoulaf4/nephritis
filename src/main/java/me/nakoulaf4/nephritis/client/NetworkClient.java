package me.nakoulaf4.nephritis.client;

import me.nakoulaf4.nephritis.network.NetworkHello;
import me.nakoulaf4.nephritis.network.NetworkPipeline;

public final class NetworkClient {
    private NetworkClient() {}

    public static void register() {
        if (!NetworkPipeline.canNegotiate()) return;
        //? if forge {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
            (net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) ->
                NetworkHello.announce(event.getConnection()));
        //? } else if neoforge {
        /*net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) -> {
                var connection = event.getConnection();
                if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(connection,
                    net.minecraft.network.ConnectionProtocol.PLAY, NetworkHello.TYPE.id())) {
                    NetworkHello.announce(connection);
                }
            });
        *///? } else if <1.21 {
        /*net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents.REGISTER.register(
            (handler, sender, client, channels) -> {
                if (channels.contains(NetworkHello.ID)) {
                    var connection = handler.getConnection();
                    NetworkPipeline.offer(connection, () -> {
                        var buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
                        buf.writeByte(me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin.network().codec());
                        sender.sendPacket(NetworkHello.ID, buf);
                    });
                }
            });
        *///? } else if >=26.1 {
        /*net.fabricmc.fabric.api.client.networking.v1.ServerboundPlayChannelEvents.REGISTER.register(
            (handler, sender, client, channels) -> {
                if (channels.contains(NetworkHello.TYPE.id())) NetworkHello.announce(handler.getConnection());
            });
        *///? } else {
        /*net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents.REGISTER.register(
            (handler, sender, client, channels) -> {
                if (channels.contains(NetworkHello.TYPE.id())) NetworkHello.announce(handler.getConnection());
            });
        *///? }
    }
}
