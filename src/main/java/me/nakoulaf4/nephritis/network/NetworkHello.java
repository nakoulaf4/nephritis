package me.nakoulaf4.nephritis.network;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;

//? if >=1.21 {
/*import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

public record NetworkHello(int codec) implements CustomPacketPayload {
    public static final Type<NetworkHello> TYPE = new Type<>(
        //? if >=1.21.11 {
        net.minecraft.resources.Identifier.fromNamespaceAndPath("nephritis", "frames_v1")
        //? } else {
        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("nephritis", "frames_v1")
        //? }
    );
    private static final StreamCodec<FriendlyByteBuf, NetworkHello> CODEC = StreamCodec.of(
        (buf, message) -> buf.writeByte(message.codec()), buf -> new NetworkHello(buf.readUnsignedByte()));

    @Override public Type<NetworkHello> type() { return TYPE; }

    public static void announce(Connection connection) {
        NetworkPipeline.offer(connection, () -> connection.send(
            new ServerboundCustomPayloadPacket(new NetworkHello(NephritisMixinPlugin.network().codec()))));
    }
*///? } else {
public record NetworkHello(int codec) {
    public static final net.minecraft.resources.ResourceLocation ID =
        new net.minecraft.resources.ResourceLocation("nephritis", "frames_v1");
    //? }

    //? if forge {
    private static net.minecraftforge.network.simple.SimpleChannel channel;

    public static void register() {
        if (!NetworkPipeline.canNegotiate()) return;
        channel = net.minecraftforge.network.NetworkRegistry.newSimpleChannel(ID, () -> "1",
            net.minecraftforge.network.NetworkRegistry.acceptMissingOr("1"),
            net.minecraftforge.network.NetworkRegistry.acceptMissingOr("1"));
        channel.registerMessage(0, NetworkHello.class,
            (message, buf) -> buf.writeByte(message.codec()), buf -> new NetworkHello(buf.readUnsignedByte()),
            (message, supplier) -> {
                var ctx = supplier.get();
                NetworkPipeline.accept(ctx.getNetworkManager(), message.codec());
                ctx.setPacketHandled(true);
            }, java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
    }

    public static void announce(Connection connection) {
        if (channel != null && channel.isRemotePresent(connection)) {
            NetworkPipeline.offer(connection, () -> connection.send(channel.toVanillaPacket(
                new NetworkHello(NephritisMixinPlugin.network().codec()),
                net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)));
        }
    }
    //? } else if neoforge {
    /*public static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        if (!NetworkPipeline.canNegotiate()) return;
        event.registrar("1").optional().playToServer(TYPE, CODEC,
            (hello, context) -> NetworkPipeline.accept(context.connection(), hello.codec()));
    }
    *///? } else if <1.21 {
    /*public static void register() {
        if (!NetworkPipeline.canNegotiate()) return;
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(ID,
            (server, player, handler, buf, sender) -> {
                if (buf.readableBytes() == 1 && handler instanceof me.nakoulaf4.nephritis.mixin.network.ListenerAccess access)
                    NetworkPipeline.accept(access.nephritis$connection(), buf.readUnsignedByte());
            });
    }
    *///? } else {
    /*public static void register() {
        if (!NetworkPipeline.canNegotiate()) return;
        //? if >=26.1 {
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        //? } else {
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playC2S().register(TYPE, CODEC);
        //? }
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(TYPE, (hello, context) -> {
            if (context.player().connection instanceof me.nakoulaf4.nephritis.mixin.network.ListenerAccess access)
                NetworkPipeline.accept(access.nephritis$connection(), hello.codec());
        });
    }
    *///? }
}
