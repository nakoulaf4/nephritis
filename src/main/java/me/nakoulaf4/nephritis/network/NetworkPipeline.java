package me.nakoulaf4.nephritis.network;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.local.LocalChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.flush.FlushConsolidationHandler;
import io.netty.util.concurrent.SingleThreadEventExecutor;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import net.minecraft.network.CompressionDecoder;
import net.minecraft.network.CompressionEncoder;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import org.slf4j.LoggerFactory;

public final class NetworkPipeline {
    private static final String GATE = "nephritis_flush";
    private static final String BATCH = "nephritis_batch";
    private static final NetworkOptions OPTIONS = NephritisMixinPlugin.network();
    //? if >=26.1 {
    /*private static final boolean PROTOCOL_775 = true;
    *///? } else {
    private static final boolean PROTOCOL_775 = false;
    //? }

    private NetworkPipeline() {}

    public static boolean writingChunk(ChannelHandlerContext ctx) {
        return ctx.pipeline().get(GATE) instanceof FlushGate gate && gate.writing == FlushGate.CHUNK;
    }

    private static int classify(Object packet) {
        if (packet instanceof ClientboundLevelChunkWithLightPacket || packet instanceof ClientboundLightUpdatePacket)
            return FlushGate.CHUNK;
        if (packet instanceof ClientboundMoveEntityPacket || packet instanceof ClientboundRotateHeadPacket
            || packet instanceof ClientboundSetEntityMotionPacket || packet instanceof ClientboundSetEntityDataPacket)
            return FlushGate.ENTITY;
        if (packet instanceof ClientboundLevelParticlesPacket || packet instanceof ClientboundSoundPacket
            || packet instanceof ClientboundSoundEntityPacket || packet instanceof ClientboundBlockUpdatePacket
            || packet instanceof ClientboundSectionBlocksUpdatePacket || packet instanceof ClientboundEntityEventPacket
            || packet instanceof ClientboundAnimatePacket || packet instanceof ClientboundUpdateAttributesPacket
            || packet instanceof ClientboundSetEquipmentPacket)
            return FlushGate.SMALL;
        return FlushGate.OTHER;
    }

    public static TickWindow activate(ChannelHandlerContext ctx) {
        NetworkEventLoops.onChannelActive(ctx.channel().eventLoop());
        if (ctx.channel() instanceof LocalChannel) {
            if (OPTIONS.deferWakeups() && ctx.handler().getClass() == Connection.class
                    && ctx.handler() instanceof BufferedWrites.Owner owner
                    && ctx.channel().eventLoop() instanceof SingleThreadEventExecutor executor) {
                owner.nephritis$install(BufferedWrites.batched(executor, false));
            }
            return null;
        }
        ChannelPipeline p = ctx.pipeline();
        if (!(ctx.channel() instanceof SocketChannel) || p.get(GATE) != null
                || p.get(FlushConsolidationHandler.class) != null) return null;
        FlushGate gate = new FlushGate(NetworkPipeline::classify, OPTIONS.flush());
        p.addBefore(ctx.name(), GATE, gate);
        if (OPTIONS.deferWakeups() && ctx.handler().getClass() == Connection.class
                && ctx.handler() instanceof BufferedWrites.Owner owner
                && ctx.channel().eventLoop() instanceof SingleThreadEventExecutor executor
                && BufferedWrites.supported(executor)) {
            gate.attach(owner, BufferedWrites.batched(executor, true));
        }
        return OPTIONS.tickFlush() ? new TickWindow(ctx.channel().eventLoop(), gate) : null;
    }

    public static boolean canNegotiate() {
        return OPTIONS.codec() != 0 && NetworkNative.available();
    }

    /** Install the receiver before announcing readiness. No packet sent on an unsupported connection. */
    public static void offer(Connection connection, Runnable announce) {
        if (!(connection instanceof NetworkEndpoint endpoint) || !canNegotiate()) return;
        Channel channel = endpoint.nephritis$channel();
        if (!(channel instanceof SocketChannel) || !channel.isActive()) return;
        channel.eventLoop().execute(() -> {
            ChannelPipeline p = channel.pipeline();
            ChannelHandlerContext decoder = p.context("decompress");
            if (!channel.isActive() || p.get(BATCH) != null || decoder == null
                || decoder.handler().getClass() != CompressionDecoder.class) return;
            p.addBefore("decompress", BATCH, new BatchDecoder(decoder, OPTIONS.codec()));
            announce.run();
        });
    }

    /** The registered, optional serverbound PLAY payload is the only activation path. */
    public static void accept(Connection connection, int codec) {
        if (codec != OPTIONS.codec() || !canNegotiate() || !(connection instanceof NetworkEndpoint endpoint)) return;
        Channel channel = endpoint.nephritis$channel();
        if (!(channel instanceof SocketChannel) || !channel.isActive()) return;
        channel.eventLoop().execute(() -> {
            ChannelPipeline p = channel.pipeline();
            ChannelHandlerContext compressor = p.context("compress");
            if (!channel.isActive() || p.get(BATCH) != null || !(p.get(GATE) instanceof FlushGate gate)
                || compressor == null || compressor.handler().getClass() != CompressionEncoder.class) return;
            BatchEncoder.Columns columns = !OPTIONS.entityColumns() ? BatchEncoder.Columns.DISABLED
                : PROTOCOL_775 ? BatchEncoder.Columns.PROTOCOL_775 : BatchEncoder.Columns.CLASSIFIED;
            p.addAfter("compress", BATCH, new BatchEncoder(compressor, gate, codec, OPTIONS.batching(), columns,
                OPTIONS.chunkCache()));
            LoggerFactory.getLogger("NephritisNetwork").debug("Enabled clientbound codec {}", codec);
        });
    }
}
