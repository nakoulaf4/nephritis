package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.CipherDecoder;
import net.minecraft.network.CipherEncoder;
import net.minecraft.network.CompressionDecoder;
import net.minecraft.network.CompressionEncoder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketDecoder;
import net.minecraft.network.PacketEncoder;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.VarLong;
import net.minecraft.network.Varint21FrameDecoder;
import net.minecraft.network.Varint21LengthFieldPrepender;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.server.Bootstrap;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;

/** Exercises Mojang's unmodified 26.1.2 packet, length, compression and cipher handlers. */
public final class MinecraftCodecTest {
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        compareIntegers();
        compareLongArrays();
        var protocol = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY));
        wire(protocol, 0, false);
        if (NetworkNative.available()) {
            for (int codec : new int[]{NetworkOptions.ZSTD, NetworkOptions.LZ4}) {
                wire(protocol, codec, false);
                wire(protocol, codec, true);
            }
        }
        System.out.println("Minecraft network interoperability passed, protocol " + SharedConstants.getProtocolVersion());
    }

    private static void compareIntegers() {
        Random random = new Random(775);
        ByteBuf expected = Unpooled.buffer(), actual = Unpooled.buffer();
        try {
            for (int i = 0; i < 10000; i++) {
                long value = random.nextLong();
                VarLong.write(expected.clear(), value);
                VarInt.write(expected, (int) value);
                WireIntegers.write(actual.clear(), value);
                WireIntegers.write(actual, (int) value);
                check(ByteBufUtil.equals(expected, actual), "Minecraft integer encoding");
                check(VarLong.read(actual) == value && VarInt.read(actual) == (int) value, "Minecraft integer decode");
            }
        } finally {
            actual.release();
            expected.release();
        }
    }

    private static void compareLongArrays() {
        var random = new Random(4072);
        for (int n : new int[]{32, 127, 128, 256, 342, 512, 1024, 16384}) {
            long[] values = random.longs(n).toArray();
            for (boolean lengthPrefix : new boolean[]{false, true}) {
                FriendlyByteBuf expected = new FriendlyByteBuf(Unpooled.buffer());
                ByteBuf actual = Unpooled.wrappedBuffer(new byte[8 * n + 16]).clear();
                try {
                    expected.writeByte(7);
                    actual.writeByte(7);
                    if (lengthPrefix) expected.writeLongArray(values);
                    else expected.writeFixedSizeLongArray(values);
                    check(WireLongs.write(actual, values, lengthPrefix), "eligible heap array");
                    check(ByteBufUtil.equals(expected, actual), "Minecraft packed long encoding");
                    var input = new FriendlyByteBuf(actual);
                    check(input.readByte() == 7, "existing prefix");
                    long[] decoded = lengthPrefix ? input.readLongArray() : input.readFixedSizeLongArray(new long[n]);
                    check(Arrays.equals(values, decoded) && !input.isReadable(), "Minecraft packed long decode");
                } finally {
                    actual.release();
                    expected.release();
                }
            }
        }
    }

    private static Cipher cipher(int mode) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CFB8/NoPadding");
        cipher.init(mode, new SecretKeySpec(new byte[16], "AES"), new IvParameterSpec(new byte[16]));
        return cipher;
    }

    private static byte[] bytes(ProtocolInfo<ClientGamePacketListener> protocol, Packet<? super ClientGamePacketListener> packet) {
        ByteBuf b = Unpooled.buffer();
        try {
            protocol.codec().encode(b, packet);
            return ByteBufUtil.getBytes(b);
        } finally {
            b.release();
        }
    }

    private static void wire(ProtocolInfo<ClientGamePacketListener> protocol, int codec, boolean late) throws Exception {
        var server = new EmbeddedChannel();
        var client = new EmbeddedChannel();
        var send = server.pipeline();
        var receive = client.pipeline();
        var gate = new FlushGate(msg -> msg instanceof ClientboundMoveEntityPacket ? FlushGate.ENTITY : FlushGate.OTHER, true);
        class Capture extends ChannelOutboundHandlerAdapter {
            int columns, plain;
            @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                ByteBuf buf = (ByteBuf) msg;
                if (buf.readableBytes() > 14 && buf.getInt(buf.readerIndex()) == -1) {
                    if (buf.getUnsignedByte(buf.readerIndex() + 14) != 0) columns++;
                } else plain++;
                ctx.write(msg, promise);
            }
        }
        Capture capture = new Capture();
        try {
            send.addLast("encrypt", new CipherEncoder(cipher(Cipher.ENCRYPT_MODE)));
            send.addLast("prepender", new Varint21LengthFieldPrepender());
            send.addLast("capture", capture);
            send.addLast("compress", new CompressionEncoder(256));
            receive.addLast("decrypt", new CipherDecoder(cipher(Cipher.DECRYPT_MODE)));
            receive.addLast("splitter", new Varint21FrameDecoder(null));
            receive.addLast("decompress", new CompressionDecoder(256, true));
            if (codec != 0) {
                send.addAfter("compress", "batch", new BatchEncoder(send.context("compress"), gate, codec, true,
                    BatchEncoder.Columns.PROTOCOL_775, true));
                receive.addBefore("decompress", "batch", new BatchDecoder(receive.context("decompress"), codec));
            }
            send.addLast("encoder", new PacketEncoder<>(protocol));
            send.addLast("gate", gate);
            receive.addLast("decoder", new PacketDecoder<>(protocol));
            class Observer extends ChannelInboundHandlerAdapter {
                int seen;
                @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
                    seen++;
                    ctx.fireChannelRead(msg);
                }
            }
            Observer observer = new Observer();
            if (late) receive.addBefore("decompress", "late-mod", observer);

            var packets = new ArrayList<Packet<? super ClientGamePacketListener>>();
            packets.add(new ClientboundKeepAlivePacket(73));
            for (int round = 0; round < 3; round++) {
                for (int id = 1; id <= 96; id++) {
                    packets.add(new ClientboundMoveEntityPacket.Rot(id, (byte) (id + round), (byte) -2, true));
                }
                packets.add(new ClientboundKeepAlivePacket(round));
            }
            for (var packet : packets) send.write(packet);
            send.flush();
            server.runPendingTasks();
            server.checkException();
            check(capture.plain == (codec == 0 ? packets.size() : 4), "vanilla barriers");
            check(capture.columns == (codec == 0 ? 0 : 3), "column frames " + capture.columns);
            int fragment = 0;
            ByteBuf datagram;
            while ((datagram = server.readOutbound()) != null) {
                try {
                    while (datagram.isReadable()) {
                        int n = Math.min(1 + fragment++ % 11, datagram.readableBytes());
                        client.writeInbound(datagram.readRetainedSlice(n));
                    }
                } finally {
                    datagram.release();
                }
            }
            for (var expected : packets) {
                Packet<? super ClientGamePacketListener> actual = client.readInbound();
                check(actual != null && Arrays.equals(bytes(protocol, expected), bytes(protocol, actual)),
                    "missing or reordered Minecraft packet");
            }
            check(client.readInbound() == null, "extra Minecraft packets");
            check(observer.seen == (late ? packets.size() : 0), "skipped late decoder");
        } finally {
            server.finishAndReleaseAll();
            client.finishAndReleaseAll();
        }
    }
}
