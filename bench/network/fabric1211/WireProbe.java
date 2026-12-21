package netbench;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.class_2535;
import net.minecraft.class_8609;

/**
 * Isolated functional test, Fabric 1.21.1 intermediary mappings. Install only
 * in a disposable loopback server. The benchmark never includes this probe.
 */
public final class WireProbe implements ModInitializer {
    @Override
    public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            try {
                var connection = class_8609.class.getDeclaredField("field_45013");
                connection.setAccessible(true);
                var socket = class_2535.class.getDeclaredField("field_11651");
                socket.setAccessible(true);
                Channel channel = (Channel) socket.get(connection.get(handler));
                if (!(channel.remoteAddress() instanceof InetSocketAddress peer)
                        || !peer.getAddress().isLoopbackAddress()) throw new IllegalStateException("Local tests only");
                var digest = MessageDigest.getInstance("SHA-256");
                channel.eventLoop().execute(() ->
                    channel.pipeline().addBefore("encoder", "bench_order", new Recorder(digest)));
            } catch (ReflectiveOperationException | java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static final class Recorder extends ChannelOutboundHandlerAdapter {
        private final MessageDigest digest;
        private boolean active;
        private int packets;

        Recorder(MessageDigest digest) { this.digest = digest; }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            if (msg instanceof ByteBuf buf && buf.isReadable()) {
                String chat = buf.getUnsignedByte(buf.readerIndex()) == 0x6c
                    ? buf.toString(StandardCharsets.ISO_8859_1) : "";
                if (active) {
                    int n = buf.readableBytes();
                    digest.update((byte) (n >>> 24));
                    digest.update((byte) (n >>> 16));
                    digest.update((byte) (n >>> 8));
                    digest.update((byte) n);
                    digest.update(ByteBufUtil.getBytes(buf));
                    packets++;
                }
                if (chat.contains("NB_SAMPLE_BEGIN")) {
                    digest.reset();
                    packets = 0;
                    active = true;
                } else if (chat.contains("NB_SAMPLE_CLOSE") && active) {
                    active = false;
                    System.out.println("NetBenchOrder " + packets + " " + HexFormat.of().formatHex(digest.digest()));
                }
            }
            ctx.write(msg, promise);
        }
    }
}
