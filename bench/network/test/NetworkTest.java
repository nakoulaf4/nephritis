package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.DefaultEventLoop;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.handler.codec.DecoderException;
import io.netty.util.concurrent.SingleThreadEventExecutor;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Run via :26.1.2-fabric:networkTest, with -PwithNetworkNative for JNI native tests. */
public final class NetworkTest {
    private static final Random RANDOM = new Random(91027);

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        boolean nativeCode = NetworkNative.available();
        check(args.length == 0 || nativeCode, "Expected a working JNI network library");
        options();
        integers();
        packedLongs();
        bufferedWrites();
        selectorWakeup();
        phaseFlush();
        particleFilter();
        eventLoops();
        bitsetTracker();
        zlib(false);
        flush();
        windows();
        retirement();
        reentrantWrites();
        if (nativeCode) {
            jniBufferOffsets();
            zlib(true);
            ciphers();
            cacheKeys();
            for (int codec : new int[]{NetworkOptions.ZSTD, NetworkOptions.LZ4}) {
                batches(codec);
                smallPacketBatches(codec);
                transportFailure(codec);
            }
        }
        System.out.println("Network tests passed. Native codecs exercised = " + nativeCode);
    }

    private static void options() throws Exception {
        var root = Files.createTempDirectory("nephritis-options-");
        var file = root.resolve("nephritis-network.properties");
        try {
            var defaults = NetworkOptions.read(root, null, false);
            check(Files.isRegularFile(file) && defaults.codec() == 0 && defaults.bitsetTracking(), "first use must speak vanilla with bitsetTracking");
            var competingTracker = NetworkOptions.read(root, null, true);
            check(!competingTracker.tracking() && !competingTracker.bitsetTracking(), "competing tracker");
            Files.writeString(file, "codec=zstd\nencryption=true\nchunkCache=true\ntickFlush=true\n");
            var disabled = NetworkOptions.read(root, "krypton", false);
            check(!disabled.serialization() && !disabled.flush() && !disabled.tickFlush() && !disabled.tracking()
                && !disabled.bitsetTracking() && !disabled.packedLongs() && !disabled.deferWakeups() && !disabled.phaseFlush()
                && !disabled.compression() && !disabled.nativeZlib() && !disabled.encryption()
                && !disabled.batching() && disabled.codec() == 0 && !disabled.entityColumns()
                && !disabled.chunkCache() && !disabled.particleFilter() && !disabled.particleBackpressure()
                && !disabled.coalesceBlockUpdates() && !disabled.thinMobVelocity() && !disabled.pacePushedMobs()
                && disabled.networkThreads() == 0, "overlapping mod");
            check(disabled.equals(NetworkOptions.read(root, "pulsenet", false)), "yields to pulsenet");
            check(!defaults.thinMobVelocity() && !defaults.pacePushedMobs() && !defaults.coalesceBlockUpdates()
                && !defaults.particleBackpressure(), "vanilla-safe opt-in defaults");
            Files.writeString(file, "deferWakeups=true\nphaseFlush=true\n");
            var withVmp = NetworkOptions.read(root, null, true, true);
            check(!withVmp.deferWakeups() && !withVmp.tracking() && !withVmp.bitsetTracking(), "yields lazy submit and tracker to vmp");
            var surgicalKrypton = NetworkOptions.read(root, new NetworkOptions.Yields(
                "krypton_fnp", "krypton_fnp", null, null, null, null, null, null, null));
            check(!surgicalKrypton.serialization() && !surgicalKrypton.compression() && !surgicalKrypton.nativeZlib()
                && !surgicalKrypton.encryption() && surgicalKrypton.codec() == 0 && !surgicalKrypton.batching()
                && surgicalKrypton.packedLongs() && surgicalKrypton.tracking() && surgicalKrypton.bitsetTracking()
                && surgicalKrypton.flush() && surgicalKrypton.deferWakeups() && surgicalKrypton.phaseFlush(),
                "surgical krypton yield keeps bitsetTracking, packedLongs, flush holds active");
            var surgicalPulse = NetworkOptions.read(root, new NetworkOptions.Yields(
                null, null, "pulsenet", null, null, "pulsenet", "pulsenet", "pulsenet", null));
            check(!surgicalPulse.flush() && !surgicalPulse.deferWakeups() && !surgicalPulse.phaseFlush()
                && !surgicalPulse.particleFilter() && surgicalPulse.networkThreads() == 0
                && surgicalPulse.tracking() && surgicalPulse.bitsetTracking()
                && surgicalPulse.serialization() && surgicalPulse.packedLongs()
                && surgicalPulse.compression() && surgicalPulse.nativeZlib(),
                "surgical pulsenet yield keeps bitsetTracking, packedLongs, nativeZlib active");
            var surgicalVmp = NetworkOptions.read(root, new NetworkOptions.Yields(
                null, null, null, "vmp", "vmp", "vmp", null, null, null));
            check(!surgicalVmp.deferWakeups() && !surgicalVmp.tracking() && !surgicalVmp.bitsetTracking()
                && surgicalVmp.networkThreads() == 0 && surgicalVmp.phaseFlush()
                && surgicalVmp.serialization() && surgicalVmp.packedLongs() && surgicalVmp.compression(),
                "surgical vmp yield keeps phaseFlush, packedLongs, compression active");
            Files.writeString(file, "tracking=true\nbitsetTracking=false\n");
            var noBitset = NetworkOptions.read(root, null, false);
            check(noBitset.tracking() && !noBitset.bitsetTracking(), "independent bitsetTracking switch");
            Files.writeString(file, "codec=zstd\nencryption=true\nchunkCache=true\ntickFlush=true\n"
                + "coalesceBlockUpdates=true\nblockCoalesceThreshold=1024\nthinMobVelocity=true\n"
                + "mobVelocityInterval=15\npacePushedMobs=true\nparticleBackpressure=true\n"
                + "backlogShedKilobytes=512\nnetworkThreads=8\n");
            var enabled = NetworkOptions.read(root, null, false);
            check(enabled.codec() == NetworkOptions.ZSTD && enabled.encryption() && enabled.chunkCache(),
                "JNI native options available on Java 17/21/25");
            check(enabled.coalesceBlockUpdates() && enabled.blockCoalesceThreshold() == 1024
                && enabled.thinMobVelocity() && enabled.mobVelocityInterval() == 15
                && enabled.pacePushedMobs() && enabled.particleBackpressure()
                && enabled.backlogShedKilobytes() == 512 && enabled.networkThreads() == 8, "new network flags");
            Files.writeString(file, "compression=false\ncodec=zstd\nchunkCache=true\nflush=false\ntickFlush=true\nphaseFlush=true\n");
            var partial = NetworkOptions.read(root, null, false);
            check(partial.codec() == 0 && !partial.chunkCache() && !partial.nativeZlib()
                && !partial.tickFlush() && !partial.deferWakeups() && !partial.phaseFlush(), "dependent settings");
            Files.writeString(file, "serialization=false\npackedLongs=true\n");
            check(!NetworkOptions.read(root, null, false).packedLongs(), "serialization master switch");
            Files.writeString(file, "deferWakeups=false\npackedLongs=false\n");
            var plain = NetworkOptions.read(root, null, false);
            check(plain.flush() && plain.serialization() && !plain.deferWakeups() && !plain.packedLongs(),
                "independent write switches");
            Files.writeString(file, "enabled=false\n");
            check(disabled.equals(NetworkOptions.read(root, null, false)), "kill switch");
            String override = System.setProperty("nephritis.network.enabled", "true");
            try {
                Files.writeString(file, "codec=zstd\nmalformed=\\u123Z\n");
                check(disabled.equals(NetworkOptions.read(root, null, false)), "unreadable configuration");
            } finally {
                if (override == null) System.clearProperty("nephritis.network.enabled");
                else System.setProperty("nephritis.network.enabled", override);
            }
        } finally {
            Files.deleteIfExists(file);
            Files.delete(root);
        }
    }

    private static void cacheKeys() throws Exception {
        byte[] data = new byte[32768];
        ByteBuf in = Unpooled.directBuffer(data.length);
        ByteBuf out = Unpooled.directBuffer();
        Deflater deflater = new Deflater();
        Inflater inflater = new Inflater();
        try {
            for (int value : new int[]{0, 0, 2, 1, 0, 1}) {
                data[data.length - 1] = (byte) value;
                check(ZlibEncoder.encode(in.clear().writeBytes(data), out.clear(), deflater, 256, true, true),
                    "cached zlib");
                out.skipBytes(WireIntegers.size(data.length));
                inflater.setInput(out.nioBuffer());
                byte[] decoded = new byte[data.length];
                check(inflater.inflate(decoded) == data.length && inflater.finished()
                    && Arrays.equals(data, decoded), "stale chunk data");
                inflater.reset();
            }
        } finally {
            inflater.end();
            deflater.end();
            in.release();
            out.release();
        }
    }

    private static void packedLongs() {
        Random random = new Random(402857);
        for (int count : new int[]{32, 63, 127, 128, 256, 342, 410, 512, 1024, 16384}) {
            long[] values = random.longs(count).toArray();
            values[0] = Long.MIN_VALUE;
            values[1] = Long.MAX_VALUE;
            for (boolean prefix : new boolean[]{true, false}) {
                for (int offset = 0; offset < 8; offset++) {
                    int size = offset + (prefix ? WireIntegers.size(count) : 0) + count * Long.BYTES;
                    ByteBuf expected = Unpooled.buffer(size, size).writeZero(offset);
                    ByteBuf actual = Unpooled.wrappedBuffer(new byte[size]).writerIndex(offset);
                    try {
                        if (prefix) WireIntegers.write(expected, count);
                        for (long value : values) expected.writeLong(value);
                        check(WireLongs.write(actual, values, prefix), "chunk array should use packed writes");
                        check(expected.equals(actual) && actual.writerIndex() == size, "packed long bytes");
                    } finally {
                        expected.release();
                        actual.release();
                    }
                }
            }
        }
        for (ByteBuf out : new ByteBuf[]{Unpooled.directBuffer(512), Unpooled.wrappedBuffer(new byte[256]).clear(),
                Unpooled.buffer(600).slice(1, 512).clear(), Unpooled.buffer(512).asReadOnly()}) {
            try {
                int index = out.writerIndex();
                check(!WireLongs.write(out, new long[32], true) && index == out.writerIndex(), "array fallback");
            } finally {
                out.release();
            }
        }
        ByteBuf small = Unpooled.wrappedBuffer(new byte[256]).clear();
        try {
            check(!WireLongs.write(small, new long[31], false) && small.writerIndex() == 0,
                "short arrays use Minecraft");
            check(WireLongs.write(small, new long[32], false) && small.writerIndex() == 256,
                "fixed-size array exact capacity");
        } finally {
            small.release();
        }
    }

    @SuppressWarnings("deprecation") // NioEventLoopGroup is available on both Netty 4.1 and 4.2.
    private static void selectorWakeup() throws Exception {
        NioEventLoopGroup group = new NioEventLoopGroup(1);
        try {
            var loop = group.next();
            var executor = (SingleThreadEventExecutor) loop;
            check(BufferedWrites.supported(executor), "ordinary NIO selector");
            var writes = new BufferedWrites(executor);
            var order = new ArrayList<Integer>();
            loop.submit(() -> order.add(0)).get(5, TimeUnit.SECONDS);
            for (int round = 0; round < 16; round++) {
                writes.buffering(true);
                for (int index = 1; index <= 64; index++) {
                    int sequence = 65 * round + index;
                    check(writes.submit(loop, () -> order.add(sequence)), "NIO buffered write");
                }
                writes.buffering(false);
                int barrier = 65 * (round + 1);
                loop.submit(() -> order.add(barrier)).get(5, TimeUnit.SECONDS);
                check(order.size() == barrier + 1, "normal submission must wake and drain buffered writes");
            }
            for (int i = 0; i < order.size(); i++) check(order.get(i) == i, "NIO FIFO order");
        } finally {
            group.shutdownGracefully(0, 5, TimeUnit.SECONDS).sync();
        }
    }

    private static void bufferedWrites() throws Exception {
        DefaultEventLoop loop = new DefaultEventLoop();
        EmbeddedChannel other = new EmbeddedChannel();
        try {
            BufferedWrites writes = new BufferedWrites(loop);
            check(!BufferedWrites.supported(loop), "unknown loop must not receive the optimization");
            var gate = new FlushGate(obj -> FlushGate.OTHER, true);
            other.pipeline().addLast(gate);
            class Owner implements BufferedWrites.Owner {
                BufferedWrites active;
                @Override public void nephritis$install(BufferedWrites w) { active = w; }
                @Override public void nephritis$buffering(boolean active) {}
                @Override public boolean nephritis$consumeDirty() { return active != null && active.consumeDirty(); }
            }
            Owner owner = new Owner();
            gate.attach(owner, writes);
            check(owner.active == writes, "active gate");
            other.pipeline().remove(gate);
            check(owner.active == null, "restore normal submissions when gate is removed");
            ArrayList<Integer> order = new ArrayList<>();
            Runnable unexpected = () -> order.add(-1);
            check(!writes.submit(loop, unexpected), "outside flush suspension");
            writes.buffering(true);
            check(!writes.submit(other.eventLoop(), unexpected), "different event loop");
            check(!loop.submit(() -> writes.submit(loop, unexpected)).get(5, TimeUnit.SECONDS),
                "different producer");
            for (int i = 0; i < 2048; i++) {
                int value = i;
                Runnable send = () -> order.add(value);
                if (i % 131 == 0) loop.execute(send);
                else check(writes.submit(loop, send), "buffered submission");
            }
            writes.buffering(false);
            check(!writes.submit(loop, unexpected), "suspension ended");
            loop.submit(() -> order.add(2048)).get(5, TimeUnit.SECONDS);
            check(order.size() == 2049, "each send executed once");
            for (int i = 0; i < order.size(); i++) check(order.get(i) == i, "Netty FIFO order");

            // Verify batched BufferedWrites preserves strict FIFO across flushes & BATCH_CAP
            BufferedWrites batched = BufferedWrites.batched(loop, false);
            ArrayList<Integer> bOrder = new ArrayList<>();
            batched.buffering(true);
            for (int i = 0; i < 2048; i++) {
                int val = i;
                Runnable send = () -> bOrder.add(val);
                if (i % 131 == 0) {
                    batched.flushPending();
                    loop.execute(send);
                } else {
                    check(batched.submit(loop, send), "batched buffered submission");
                }
            }
            batched.buffering(false);
            check(batched.consumeDirty(), "batched dirty flag");
            loop.submit(() -> bOrder.add(2048)).get(5, TimeUnit.SECONDS);
            check(bOrder.size() == 2049, "batched send count");
            for (int i = 0; i < bOrder.size(); i++) check(bOrder.get(i) == i, "batched FIFO order");
        } finally {
            other.finishAndReleaseAll();
            loop.shutdownGracefully(0, 5, TimeUnit.SECONDS).sync();
        }
    }

    private static void integers() {
        ByteBuf buf = Unpooled.buffer();
        try {
            for (int i = 0; i < 50000; i++) {
                long v = i < 192 ? (1L << (i / 3)) + (i % 3 - 1) : RANDOM.nextLong();
                WireIntegers.write(buf.clear(), v);
                check(WireIntegers.size(v) == buf.readableBytes(), "VarLong size");
                verifyBytes(buf, v);
                WireIntegers.write(buf.clear(), (int) v);
                check(WireIntegers.size((int) v) == buf.readableBytes(), "VarInt size");
                verifyBytes(buf, v & 0xffffffffL);
            }
        } finally {
            buf.release();
        }
    }

    private static void verifyBytes(ByteBuf buf, long remaining) {
        do {
            int b = (int) remaining & 127;
            remaining >>>= 7;
            check(buf.readUnsignedByte() == (remaining == 0 ? b : b | 128), "wire representation");
        } while (remaining != 0);
        check(!buf.isReadable(), "trailing bytes");
    }

    private static void jniBufferOffsets() {
        byte[] payload = new byte[]{4, 0x11, 0x22, 0x33, 0x44, 4, 0x55, 0x66, 0x77, (byte) 0x88};
        ByteBuffer src = ByteBuffer.allocateDirect(64);
        for (int i = 0; i < 64; i++) src.put(i, (byte) 0xAA);
        src.position(7).limit(7 + payload.length);
        src.slice().put(payload);

        ByteBuffer dst = ByteBuffer.allocateDirect(256);
        for (int i = 0; i < 256; i++) dst.put(i, (byte) 0xBB);
        dst.position(13).limit(13 + 128);

        int zstdLen = NetworkNative.invoke(NetworkNative.ZSTD, src, dst, null);
        check(zstdLen > 0, "JNI ZSTD with non-zero positions");
        check(dst.get(12) == (byte) 0xBB, "JNI must not overwrite before dst.position()");

        ByteBuffer packed = dst.duplicate();
        packed.position(13).limit(13 + zstdLen);
        ByteBuffer decoded = ByteBuffer.allocateDirect(64);
        for (int i = 0; i < 64; i++) decoded.put(i, (byte) 0xCC);
        decoded.position(5).limit(5 + payload.length);
        ByteBuffer index = ByteBuffer.allocateDirect(64);
        index.position(4).limit(4 + 16);

        int outLen = NetworkNative.invoke(NetworkNative.UNZSTD, packed, decoded, index);
        check(outLen == payload.length, "JNI UNZSTD exact length with non-zero positions");
        check(decoded.get(4) == (byte) 0xCC, "JNI UNZSTD guard byte");
        byte[] actual = new byte[payload.length];
        decoded.duplicate().get(actual);
        check(Arrays.equals(payload, actual), "JNI UNZSTD payload equality");
        check(index.getInt(4) == 1 && index.getInt(8) == 6 && index.getInt(12) == 4 && index.getInt(16) == 4,
            "JNI UNZSTD index table at non-zero aux position");

        // Reject non-direct and read-only buffers safely
        check(NetworkNative.invoke(NetworkNative.ZLIB, ByteBuffer.wrap(payload), dst, null) == -1, "reject heap input");
        check(NetworkNative.invoke(NetworkNative.ZLIB, src, ByteBuffer.allocate(128), null) == -1, "reject heap output");
        check(NetworkNative.invoke(NetworkNative.ZLIB, src, dst.asReadOnlyBuffer(), null) == -1, "reject read-only output");
    }

    private static void zlib(boolean nativeCode) throws Exception {
        Deflater d = new Deflater();
        Inflater i = new Inflater();
        try {
            for (int size : new int[]{0, 1, 255, 256, 257, 8191, 8192, 65536, 524288, 8 * 1024 * 1024}) {
                byte[] data = new byte[size];
                RANDOM.nextBytes(data);
                ByteBuf in = Unpooled.directBuffer(size + 2).writeShort(42).writeBytes(data).skipBytes(2);
                ByteBuf out = Unpooled.directBuffer(16).writeByte(22);
                try {
                    boolean handled = ZlibEncoder.encode(in, out, d, 256, nativeCode, nativeCode);
                    check(handled == (size >= 256), "threshold");
                    check(out.readByte() == 22, "prefix");
                    if (!handled) {
                        check(in.readerIndex() == 2 && !out.isReadable(), "fallback consumed bytes");
                        continue;
                    }
                    check(!in.isReadable(), "did not consume input");
                    out.skipBytes(WireIntegers.size(size));
                    byte[] decoded = new byte[size];
                    i.setInput(out.nioBuffer());
                    check(i.inflate(decoded) == size && i.finished(), "invalid zlib stream");
                    check(Arrays.equals(data, decoded), "zlib payload");
                    i.reset();
                } finally {
                    in.release();
                    out.release();
                }
            }
        } finally {
            d.end();
            i.end();
        }
    }

    private static void ciphers() throws Exception {
        byte[] key = new byte[16], iv = new byte[16];
        RANDOM.nextBytes(key);
        RANDOM.nextBytes(iv);
        var secret = new SecretKeySpec(key, "AES");
        for (int mode : new int[]{Cipher.ENCRYPT_MODE, Cipher.DECRYPT_MODE}) {
            Cipher baseline = Cipher.getInstance("AES/CFB8/NoPadding");
            Cipher test = Cipher.getInstance("AES/CFB8/NoPadding");
            baseline.init(mode, secret, new IvParameterSpec(iv));
            test.init(mode, secret, new IvParameterSpec(iv));
            CipherStream.remember(test, secret);
            CipherStream stream = CipherStream.take(test);
            check(stream != null && CipherStream.take(test) == null, "cipher ownership");
            for (int n : new int[]{1, 9, 8192, 3, 1, 16, 16384, 65535, 14, 9900, 5, 8194, 8192, 33}) {
                byte[] input = new byte[n];
                RANDOM.nextBytes(input);
                ByteBuf src = Unpooled.directBuffer().writeByte(1).writeBytes(input).skipBytes(1);
                ByteBuf dst = Unpooled.directBuffer().writeByte(2);
                if (n == 8194 || n == 33) {
                    src.release();
                    src = Unpooled.wrappedBuffer(Arrays.copyOfRange(input, 0, 6), Arrays.copyOfRange(input, 6, n));
                    dst = Unpooled.compositeBuffer().addComponents(true,
                        dst.writeZero(4), Unpooled.buffer(n).writeZero(n)).writerIndex(1);
                }
                try {
                    stream.update(mode == Cipher.ENCRYPT_MODE, src, dst);
                    check(!src.isReadable() && dst.readByte() == 2, "cipher indices");
                    check(Arrays.equals(ByteBufUtil.getBytes(dst), baseline.update(input)), "CFB8 continuity");
                } finally {
                    src.release();
                    dst.release();
                }
            }
        }
    }

    private static void windows() {
        class Count extends ChannelOutboundHandlerAdapter {
            int flushes;
            @Override public void write(ChannelHandlerContext ctx, Object value, ChannelPromise p) {
                p.setSuccess();
            }
            @Override public void flush(ChannelHandlerContext ctx) { flushes++; }
        }
        Count count = new Count();
        FlushGate gate = new FlushGate(msg -> msg instanceof Integer ? FlushGate.ENTITY : FlushGate.OTHER, true);
        EmbeddedChannel ch = new EmbeddedChannel(count, gate);
        try {
            ch.freezeTime();
            TickWindow window = new TickWindow(ch.eventLoop(), gate);
            TickWindow.begin();
            for (int i = 0; i < 64; i++) {
                window.beforeSend();
                ch.runPendingTasks();
                ch.pipeline().writeAndFlush(i);
                ch.runPendingTasks();
            }
            check(count.flushes == 0, "early tick flush");
            TickWindow.end();
            ch.runPendingTasks();
            check(count.flushes == 1, "missing tick flush");
            TickWindow.begin();
            window.beforeSend();
            ch.runPendingTasks();
            ch.pipeline().writeAndFlush(65);
            ch.advanceTimeBy(3, TimeUnit.MILLISECONDS);
            ch.runScheduledPendingTasks();
            check(count.flushes == 2, "stalled tick did not drain");
            TickWindow.end();
            ch.runPendingTasks();
            for (int i = 0; i < 128; i++) ch.pipeline().writeAndFlush(i);
            check(count.flushes == 3, "unbounded flush consolidation");
            ch.pipeline().writeAndFlush(66);
            ch.unsafe().outboundBuffer().setUserDefinedWritability(1, false);
            ch.runPendingTasks();
            check(count.flushes == 4, "missed writability change");
            ch.unsafe().outboundBuffer().setUserDefinedWritability(1, true);
            ch.pipeline().writeAndFlush(67);
            ch.pipeline().remove(gate);
            check(count.flushes == 5, "pending flush lost on removal");
        } finally {
            TickWindow.end();
            ch.finishAndReleaseAll();
        }
    }

    private static void retirement() {
        EmbeddedChannel ch = new EmbeddedChannel();
        FlushGate gate = new FlushGate(m -> FlushGate.CHUNK, false);
        var p = ch.pipeline();
        p.addLast("compress", new ChannelOutboundHandlerAdapter());
        p.addLast("batch", new BatchEncoder(p.context("compress"), gate, NetworkOptions.ZSTD, true, BatchEncoder.Columns.DISABLED, false));
        p.addLast("gate", gate);
        try {
            ByteBuf cancelled = Unpooled.buffer().writeByte(9);
            ChannelPromise rejected = ch.newPromise();
            rejected.cancel(false);
            p.write(cancelled, rejected);
            check(cancelled.refCnt() == 0, "cancelled buffer leak");
            ByteBuf first = Unpooled.buffer().writeByte(1);
            ChannelFuture future = p.write(first);
            check(!future.cancel(false), "queued promise should be uncancellable");
            p.remove("batch");
            p.flush();
            check(ch.readOutbound() == first && future.isSuccess(), "removed handler lost pending bytes");
            first.release();
            p.addAfter("compress", "batch", new BatchEncoder(p.context("compress"), gate, NetworkOptions.ZSTD, true, BatchEncoder.Columns.DISABLED, false));
            p.addAfter("compress", "late", new ChannelOutboundHandlerAdapter());
            ByteBuf a = Unpooled.buffer().writeZero(4096);
            ByteBuf b = Unpooled.buffer().writeZero(4096);
            p.write(a);
            p.writeAndFlush(b);
            check(ch.readOutbound() == a && ch.readOutbound() == b, "late handler bypassed");
            a.release();
            b.release();
        } finally {
            ch.finishAndReleaseAll();
        }
    }

    private static void reentrantWrites() {
        EmbeddedChannel ch = new EmbeddedChannel();
        FlushGate gate = new FlushGate(m -> ((ByteBuf) m).getByte(0) == 6
            ? FlushGate.OTHER : FlushGate.CHUNK, false);
        var p = ch.pipeline();
        StringBuilder seen = new StringBuilder();
        p.addLast("compress", new ChannelOutboundHandlerAdapter() {
            @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                ByteBuf b = (ByteBuf) msg;
                seen.append(b.readUnsignedByte());
                b.release();
                promise.setSuccess();
            }
        });
        p.addLast("batch", new BatchEncoder(p.context("compress"), gate, NetworkOptions.ZSTD, true,
            BatchEncoder.Columns.DISABLED, false));
        p.addLast("gate", gate);
        try {
            ChannelFuture first = p.write(Unpooled.buffer().writeByte(1));
            first.addListener(f -> p.writeAndFlush(Unpooled.buffer().writeByte(3)));
            ChannelFuture second = p.writeAndFlush(Unpooled.buffer().writeByte(2));
            ch.runPendingTasks();
            check(first.isSuccess() && second.isSuccess(), "reentrant fallback promises");
            check("123".contentEquals(seen), "reentrant fallback reordered bytes " + seen);
            p.write(Unpooled.buffer().writeByte(4)).addListener(
                f -> p.writeAndFlush(Unpooled.buffer().writeByte(7)));
            p.write(Unpooled.buffer().writeByte(5));
            p.writeAndFlush(Unpooled.buffer().writeByte(6));
            check("1234567".contentEquals(seen), "nested write overtook a barrier " + seen);
            p.write(Unpooled.buffer().writeByte(8)).addListener(
                f -> p.write(Unpooled.buffer().writeByte(10)));
            p.writeAndFlush(Unpooled.buffer().writeByte(9));
            check("123456789".contentEquals(seen), "nested write implicitly flushed");
            p.flush();
            check("12345678910".contentEquals(seen), "nested write lost");
        } finally {
            ch.finishAndReleaseAll();
        }
    }

    private static void flush() {
        class Counter extends ChannelOutboundHandlerAdapter {
            int count;
            final java.util.List<Object> sent = new java.util.ArrayList<>();
            final java.util.List<Object> buffer = new java.util.ArrayList<>();
            // EmbeddedChannel's transport drains pending tasks during each write.
            // Terminate writes here to model a single socket event-loop turn.
            @Override public void write(ChannelHandlerContext ctx, Object value, ChannelPromise p) {
                buffer.add(value);
                p.setSuccess();
            }
            @Override public void flush(ChannelHandlerContext ctx) {
                count++;
                sent.addAll(buffer);
                buffer.clear();
            }
        }
        Counter counter = new Counter();
        FlushGate gate = new FlushGate(msg -> msg instanceof Integer ? FlushGate.ENTITY : FlushGate.OTHER, true);
        EmbeddedChannel ch = new EmbeddedChannel(counter, gate);
        try {
            for (int i = 0; i < 64; i++) ch.pipeline().writeAndFlush(i);
            ch.runPendingTasks();
            check(counter.count == 1, "burst flush count " + counter.count);
            for (int i = 0; i < 64; i++) check(Integer.valueOf(i).equals(counter.sent.get(i)), "burst order");
            ch.pipeline().writeAndFlush(90);
            ch.pipeline().writeAndFlush("barrier");
            check(Integer.valueOf(90).equals(counter.sent.get(64)), "before barrier");
            check("barrier".equals(counter.sent.get(65)), "barrier held");
            ch.runPendingTasks();
            check(counter.count == 3, "stale flush");
            ch.pipeline().write(91);
            ch.runPendingTasks();
            check(counter.sent.size() == 66, "implicit flush");
            ch.pipeline().flush();
            ch.runPendingTasks();
            check(Integer.valueOf(91).equals(counter.sent.get(66)), "explicit flush");
        } finally {
            ch.finishAndReleaseAll();
        }
    }

    private static void transportFailure(int codec) {
        var server = new EmbeddedChannel();
        var p = server.pipeline();
        var gate = new FlushGate(m -> FlushGate.ENTITY, false);
        var cause = new java.nio.channels.ClosedChannelException();
        int[] frames = {0};
        p.addLast("transport", new ChannelOutboundHandlerAdapter() {
            @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                ByteBuf buf = (ByteBuf) msg;
                try {
                    if (buf.getInt(4) == BatchEncoder.MAGIC && buf.getUnsignedByte(9) == BatchEncoder.MAX_PACKETS)
                        frames[0]++;
                } finally {
                    buf.release();
                    promise.tryFailure(cause);
                }
            }
        });
        p.addLast("compress", new ChannelOutboundHandlerAdapter());
        p.addLast("batch", new BatchEncoder(p.context("compress"), gate, codec, true,
            BatchEncoder.Columns.CLASSIFIED, false));
        p.addLast("gate", gate);
        try {
            var packets = new ByteBuf[BatchEncoder.MAX_PACKETS];
            var writes = new ChannelFuture[packets.length];
            for (int i = 0; i < writes.length; i++) {
                packets[i] = Unpooled.buffer().writeByte(7).writeByte(i).writeZero(8);
                writes[i] = p.write(packets[i]);
            }
            check(frames[0] == 1, "entity limit must form one complete batch");
            for (int i = 0; i < writes.length; i++) {
                check(writes[i].cause() == cause && packets[i].refCnt() == 0, "lost transport failure");
            }
        } finally {
            server.finishAndReleaseAll();
        }
    }

    private static void batches(int codec) {
        var client = new EmbeddedChannel();
        var server = new EmbeddedChannel();
        var gate = new FlushGate(msg -> FlushGate.CHUNK, true);
        var outbound = server.pipeline();
        var inbound = client.pipeline();
        inbound.addLast("decompress", new ChannelInboundHandlerAdapter());
        inbound.addBefore("decompress", "unpack", new BatchDecoder(inbound.context("decompress"), codec));
        outbound.addLast("compress", new ChannelOutboundHandlerAdapter());
        outbound.addLast("batch", new BatchEncoder(outbound.context("compress"), gate, codec, true, BatchEncoder.Columns.DISABLED, true));
        outbound.addLast("gate", gate);
        try {
            var pending = new ChannelFuture[32];
            for (int i = 0; i < pending.length; i++) {
                pending[i] = outbound.write(Unpooled.buffer().writeInt(i).writeZero(1024));
                check(!pending[i].isDone(), "premature completion");
            }
            outbound.flush();
            server.runPendingTasks();
            ByteBuf batch = server.readOutbound();
            check(server.readOutbound() == null && batch.getInt(4) == BatchEncoder.MAGIC, "batch envelope " + codec + "/" + batch + " " + ByteBufUtil.hexDump(batch, 0, 16));
            for (int field : new int[]{8, 9, 10, 14, -1}) {
                ByteBuf invalid = batch.copy();
                switch (field) {
                    case 8 -> invalid.setByte(8, 0);
                    case 9 -> invalid.setByte(9, 31);
                    case 10 -> invalid.setInt(10, BatchEncoder.MAX_BYTES + 1);
                    case 14 -> invalid.setByte(14, 99);
                    default -> invalid.writerIndex(invalid.writerIndex() - 1);
                }
                try {
                    client.writeInbound(invalid);
                    throw new AssertionError("malformed frame accepted");
                } catch (DecoderException expected) {
                    check(client.readInbound() == null && invalid.refCnt() == 0, "partial dispatch or leak");
                }
            }
            client.writeInbound(batch);
            for (int i = 0; i < pending.length; i++) {
                check(pending[i].isSuccess(), "write promise");
                ByteBuf payload = client.readInbound();
                check(payload.readInt() == i && payload.readableBytes() == 1024, "batch order");
                payload.release();
            }
            check(client.readInbound() == null, "extra packet");
            ByteBuf single = Unpooled.buffer().writeInt(99);
            outbound.writeAndFlush(single);
            server.runPendingTasks();
            check(server.readOutbound() == single, "tiny fallback");
            client.writeInbound(single);
            check(client.readInbound() == single, "vanilla passthrough");
            single.release();
            ByteBuf abandoned = Unpooled.buffer().writeZero(512);
            ChannelFuture promise = outbound.write(abandoned);
            server.close();
            check(promise.isDone() && !promise.isSuccess() && abandoned.refCnt() == 0, "close lifecycle");
        } finally {
            server.finishAndReleaseAll();
            client.finishAndReleaseAll();
        }
    }

    private static void phaseFlush() {
        final class FakeHolder implements PhaseFlush.Holder {
            boolean suspended;
            int begins, ends;
            @Override public boolean nephritis$isSuspended() { return suspended; }
            @Override public void nephritis$beginPhaseHold() { suspended = true; begins++; }
            @Override public void nephritis$endPhaseHold() { suspended = false; ends++; }
        }
        FakeHolder active = new FakeHolder(), idle = new FakeHolder();
        // Before-tick hands off to tickChildren without premature endPhaseHold
        PhaseFlush.beginBeforeTick();
        check(PhaseFlush.isArmed(), "before-tick armed");
        PhaseFlush.holdIfArmed(active);
        check(active.suspended && active.begins == 1 && !idle.suspended, "only active holder suspended");
        PhaseFlush.handoffToTickChildren();
        check(!PhaseFlush.isArmed() && active.ends == 0, "handoff clears without flushing");
        active.suspended = false; // simulate vanilla tickChildren resumeFlushing

        // After-tick holds only active sender and flushes once at tickServer end
        PhaseFlush.beginAfterTick();
        PhaseFlush.holdIfArmed(active);
        PhaseFlush.holdIfArmed(active); // duplicate ignored
        check(active.begins == 2 && active.suspended, "after-tick single hold");
        PhaseFlush.endTickServer();
        check(!active.suspended && active.ends == 1 && idle.begins == 0 && idle.ends == 0, "after-tick flush once");

        // Packet phase holds during burst and flushes when queue empties
        PhaseFlush.enterWaitPhase();
        PhaseFlush.beforePollTask();
        PhaseFlush.holdIfArmed(active);
        PhaseFlush.afterPollTask(true); // more tasks queued, < 1ms
        check(active.suspended, "still held mid-burst");
        PhaseFlush.afterPollTask(false); // queue drained -> flush!
        check(!active.suspended && active.ends == 2, "flushed when burst drains");
        PhaseFlush.beforePollTask();
        PhaseFlush.holdIfArmed(active);
        PhaseFlush.beforeWaitForTasks(); // never sleep while holding!
        check(!active.suspended && active.ends == 3, "flushed before parking");
        PhaseFlush.exitWaitPhase();
    }

    private static void particleFilter() {
        check(ParticleFilter.evaluateStatus(0, 0) == 0, "ALL keeps unchanged");
        check(ParticleFilter.evaluateStatus(2, 1) == 1, "MINIMAL drops");
        check(ParticleFilter.evaluateStatus(1, 0) == 1, "DECREASED drops 1/3");
        check(ParticleFilter.evaluateStatus(1, 1) == 2 && ParticleFilter.evaluateStatus(1, 2) == 2,
            "DECREASED keeps 2/3 marked alwaysShow");
        var state = new ParticleFilter.BackpressureState();
        var ch = new EmbeddedChannel();
        try {
            // Healthy empty outbound buffer never sheds
            check(!state.shouldShed(ch, 1024, 1_000_000_000L), "healthy channel");
            ch.write(Unpooled.wrappedBuffer(new byte[2048]));
            // First hit starts timer, does not shed yet
            check(!state.shouldShed(ch, 1024, 1_000_000_000L), "grace window start");
            check(!state.shouldShed(ch, 1024, 1_200_000_000L), "grace window < 250ms");
            // After >= 250ms sustained backlog, shed particles
            check(state.shouldShed(ch, 1024, 1_260_000_000L), "shed after 250ms backlog");
            // Draining resets immediately
            ch.flush();
            check(!state.shouldShed(ch, 1024, 1_300_000_000L), "resume after drain");
        } finally {
            ch.finishAndReleaseAll();
        }
    }

    private static void eventLoops() {
        check(NetworkEventLoops.resolveThreadCount(0, 100, true) == 0, "vanilla explicit");
        check(NetworkEventLoops.resolveThreadCount(12, 20, true) == 12, "explicit count");
        check(NetworkEventLoops.resolveThreadCount(200, 20, true) == 64, "clamped max 64");
        check(NetworkEventLoops.resolveThreadCount(-1, 100, false) == 0, "auto off on integrated");
        check(NetworkEventLoops.resolveThreadCount(-2, 16, true) == 16, "forced per-player");
        var loops = new DefaultEventLoop[]{new DefaultEventLoop(), new DefaultEventLoop(), new DefaultEventLoop()};
        try {
            var chooser = (NetworkEventLoops.LeastLoadedChooser) NetworkEventLoops.chooserFactory().newChooser(loops);
            chooser.adjust(loops[0], 3);
            chooser.adjust(loops[1], 1);
            chooser.adjust(loops[2], 5);
            check(chooser.next() == loops[1], "least loaded loop chosen");
            chooser.adjust(loops[1], -1);
            check(chooser.next() == loops[1], "zero-load loop chosen");
        } finally {
            for (var loop : loops) loop.shutdownGracefully(0, 1, TimeUnit.SECONDS);
        }
    }

    private static void smallPacketBatches(int codec) {
        var client = new EmbeddedChannel();
        var server = new EmbeddedChannel();
        var gate = new FlushGate(msg -> FlushGate.SMALL, true);
        var outbound = server.pipeline();
        var inbound = client.pipeline();
        inbound.addLast("decompress", new ChannelInboundHandlerAdapter());
        inbound.addBefore("decompress", "unpack", new BatchDecoder(inbound.context("decompress"), codec));
        outbound.addLast("compress", new ChannelOutboundHandlerAdapter());
        outbound.addLast("batch", new BatchEncoder(outbound.context("compress"), gate, codec, true, BatchEncoder.Columns.CLASSIFIED, false));
        outbound.addLast("gate", gate);
        try {
            // 20 identical-pattern small particle/sound packets (~36 bytes each, < 256B vanilla threshold individually)
            for (int i = 0; i < 20; i++) {
                ByteBuf p = Unpooled.buffer(36);
                p.writeByte(0x29).writeBoolean(false).writeDouble(10.0 + i * 0.1).writeDouble(64.0).writeDouble(10.0).writeInt(1);
                outbound.write(p);
            }
            outbound.flush();
            server.runPendingTasks();
            ByteBuf frame = server.readOutbound();
            check(server.readOutbound() == null && frame != null && frame.getInt(4) == BatchEncoder.MAGIC,
                "small packets compressed together for codec " + codec);
            check(frame.getByte(14) == 0, "SMALL packets use row layout, not entity columns");
            check(frame.readableBytes() < 20 * 30, "small packet batch actually shrank payload");
            client.writeInbound(frame);
            for (int i = 0; i < 20; i++) {
                ByteBuf out = client.readInbound();
                check(out != null && out.readByte() == 0x29 && !out.readBoolean()
                    && Math.abs(out.readDouble() - (10.0 + i * 0.1)) < 1e-9, "small packet round-trip order " + i);
                out.release();
            }
            check(client.readInbound() == null, "no extra small packets");
        } finally {
            server.finishAndReleaseAll();
            client.finishAndReleaseAll();
        }
    }

    private static boolean cylindricalChunkTracked(int pcx, int pcz, int vd, int ecx, int ecz) {
        int dx = Math.max(0, Math.abs(ecx - pcx) - 1);
        int dz = Math.max(0, Math.abs(ecz - pcz) - 1);
        long d0 = Math.max(0, dx - 1);
        long d1 = Math.max(0, dz - 1);
        long distSq = d0 * d0 + d1 * d1;
        long r = vd;
        return distSq < r * r;
    }

    private static void bitsetTracker() {
        // Test 1: Randomized multi-tick oracle (100 players, 600 entities, cylindrical 1.21+ & Chebyshev 1.20.1,
        // pending chunks sent/dropped, spectator flips, tier mount/dismount, view-distance changes, joins/leaves).
        for (boolean cylindrical : new boolean[]{true, false}) {
            var rng = new Random(cylindrical ? 202601L : 202602L);
            var core = new BitsetTrackerCore();
            final int MAX_P = 128;
            final int MAX_E = 700;
            boolean[] pAlive = new boolean[MAX_P];
            double[] px = new double[MAX_P], pz = new double[MAX_P];
            int[] pvd = new int[MAX_P];
            boolean[] pSpec = new boolean[MAX_P];
            int[] pOwnEntity = new int[MAX_P];
            Arrays.fill(pOwnEntity, -1);
            // Per-player pending-chunk set (simulated unsent chunks)
            java.util.HashSet<Long>[] pendingChunks = new java.util.HashSet[MAX_P];
            for (int i = 0; i < MAX_P; i++) pendingChunks[i] = new java.util.HashSet<>();

            // Entities tracked by logical id -> current dense slot
            boolean[] eAlive = new boolean[MAX_E];
            int[] eSlot = new int[MAX_E];
            int[] slotToId = new int[MAX_E];
            Arrays.fill(eSlot, -1);
            Arrays.fill(slotToId, -1);
            double[] ex = new double[MAX_E], ey = new double[MAX_E], ez = new double[MAX_E];
            int[] eRange = new int[MAX_E];
            int[] eSelfPid = new int[MAX_E];
            boolean[] eCustom = new boolean[MAX_E];
            boolean[] eSpecOnly = new boolean[MAX_E];
            // Ground-truth mirror of onSpawn/onDespawn callbacks
            boolean[][] seenMirror = new boolean[MAX_E][MAX_P];

            BitsetTrackerCore.Host host = new BitsetTrackerCore.Host() {
                @Override public boolean isChunkTracked(int pid, int ecx, int ecz) {
                    if (!pAlive[pid]) return false;
                    if (!cylindrical) return true;
                    int cpx = ((int) Math.floor(px[pid])) >> 4;
                    int cpz = ((int) Math.floor(pz[pid])) >> 4;
                    if (!cylindricalChunkTracked(cpx, cpz, pvd[pid], ecx, ecz)) return false;
                    return !pendingChunks[pid].contains(BitsetTrackerCore.chunkKey(ecx, ecz));
                }
                @Override public boolean broadcastToPlayer(int entitySlot, int pid) {
                    int id = slotToId[entitySlot];
                    if (eSelfPid[id] >= 0) {
                        return !pSpec[eSelfPid[id]] || pSpec[pid];
                    }
                    // Deterministic custom predicate for modded entities
                    return ((id + pid) & 3) != 0;
                }
                @Override public void onSpawn(int entitySlot, int pid) {
                    int id = slotToId[entitySlot];
                    check(!seenMirror[id][pid], "duplicate spawn id=" + id + " pid=" + pid);
                    seenMirror[id][pid] = true;
                }
                @Override public void onDespawn(int entitySlot, int pid) {
                    int id = slotToId[entitySlot];
                    check(seenMirror[id][pid], "despawn without spawn id=" + id + " pid=" + pid);
                    seenMirror[id][pid] = false;
                }
                @Override public void onSlotMoved(int oldSlot, int newSlot) {
                    int id = slotToId[oldSlot];
                    slotToId[newSlot] = id;
                    slotToId[oldSlot] = -1;
                    if (id >= 0) eSlot[id] = newSlot;
                }
            };

            // Add 90 players (crosses 64-player 1->2 word boundary!)
            int nextEntityId = 0;
            for (int k = 0; k < 90; k++) {
                double x = (rng.nextDouble() - 0.5) * 400.0;
                double z = (rng.nextDouble() - 0.5) * 400.0;
                int vd = 4 + rng.nextInt(9);
                boolean spec = rng.nextInt(6) == 0;
                int pid = core.addPlayer(x, z, vd, spec);
                pAlive[pid] = true; px[pid] = x; pz[pid] = z; pvd[pid] = vd; pSpec[pid] = spec;
                // Add player as a tracked entity (Tier 2 range 512)
                int id = nextEntityId++;
                eAlive[id] = true; ex[id] = x; ey[id] = 64.0; ez[id] = z;
                eRange[id] = 512; eSelfPid[id] = pid; eCustom[id] = true; eSpecOnly[id] = spec;
                pOwnEntity[pid] = id;
                int slot = core.addEntity(x, 64.0, z, 512, pid, true, spec);
                eSlot[id] = slot; slotToId[slot] = id;
                core.updateSingleEntity(slot, host);
                core.updateSinglePlayer(pid, host);
            }
            // Add 450 non-player entities across all 3 tiers (64, 96, 128, 160, 256)
            int[] ranges = {48, 64, 64, 64, 96, 128, 160, 256};
            for (int k = 0; k < 450; k++) {
                int id = nextEntityId++;
                double x = (rng.nextDouble() - 0.5) * 450.0;
                double z = (rng.nextDouble() - 0.5) * 450.0;
                int r = ranges[rng.nextInt(ranges.length)];
                boolean custom = rng.nextInt(20) == 0;
                eAlive[id] = true; ex[id] = x; ey[id] = 64.0; ez[id] = z;
                eRange[id] = r; eSelfPid[id] = -1; eCustom[id] = custom; eSpecOnly[id] = false;
                int slot = core.addEntity(x, 64.0, z, r, -1, custom, false);
                eSlot[id] = slot; slotToId[slot] = id;
                core.updateSingleEntity(slot, host);
            }

            for (int tick = 0; tick < 80; tick++) {
                // Random player actions: move, teleport, VD change, spectator toggle, pending chunk send/drop, leave/join
                for (int pid = 0; pid < MAX_P; pid++) {
                    if (!pAlive[pid]) continue;
                    if (rng.nextInt(3) == 0) {
                        if (rng.nextInt(15) == 0) {
                            px[pid] = (rng.nextDouble() - 0.5) * 450.0;
                            pz[pid] = (rng.nextDouble() - 0.5) * 450.0;
                        } else {
                            px[pid] += (rng.nextDouble() - 0.5) * 28.0;
                            pz[pid] += (rng.nextDouble() - 0.5) * 28.0;
                        }
                    }
                    if (rng.nextInt(25) == 0) pvd[pid] = 3 + rng.nextInt(10);
                    if (rng.nextInt(25) == 0) pSpec[pid] = !pSpec[pid];
                    // Simulate pending chunk arrival/drop
                    if (cylindrical && rng.nextInt(5) == 0) {
                        int cpx = ((int) Math.floor(px[pid])) >> 4;
                        int cpz = ((int) Math.floor(pz[pid])) >> 4;
                        int cx = cpx + rng.nextInt(7) - 3;
                        int cz = cpz + rng.nextInt(7) - 3;
                        long ck = BitsetTrackerCore.chunkKey(cx, cz);
                        if (!pendingChunks[pid].remove(ck)) pendingChunks[pid].add(ck);
                        core.onPlayerChunkChanged(pid, cx, cz);
                    }
                    core.updatePlayerInput(pid, px[pid], pz[pid], pvd[pid], pSpec[pid]);
                    int own = pOwnEntity[pid];
                    ex[own] = px[pid]; ez[own] = pz[pid]; eSpecOnly[own] = pSpec[pid];
                    core.updateEntityInput(eSlot[own], ex[own], ey[own], ez[own], eRange[own], pSpec[pid], false);
                }
                // Random entity movement + passenger tier promotion/demotion
                for (int id = 0; id < nextEntityId; id++) {
                    if (!eAlive[id] || eSelfPid[id] >= 0) continue;
                    if (rng.nextInt(4) == 0) {
                        ex[id] += (rng.nextDouble() - 0.5) * 24.0;
                        ez[id] += (rng.nextDouble() - 0.5) * 24.0;
                    }
                    if (rng.nextInt(40) == 0) {
                        // Simulate player mounting/dismounting vehicle across tiers 0 <-> 1 <-> 2
                        eRange[id] = ranges[rng.nextInt(ranges.length)];
                    }
                    core.updateEntityInput(eSlot[id], ex[id], ey[id], ez[id], eRange[id], false, eCustom[id]);
                }
                // Player disconnect + reconnect exercising free_list reuse
                if (tick == 20 || tick == 45) {
                    for (int pid = 0; pid < 15; pid++) {
                        if (!pAlive[pid]) continue;
                        int own = pOwnEntity[pid];
                        pAlive[pid] = false;
                        pendingChunks[pid].clear();
                        core.removePlayer(pid, host);
                        for (int id = 0; id < nextEntityId; id++) check(!seenMirror[id][pid], "stale seen after removePlayer");
                        eAlive[own] = false;
                        core.removeEntity(eSlot[own], host);
                        eSlot[own] = -1;
                        Arrays.fill(seenMirror[own], false);
                    }
                }
                if (tick == 25 || tick == 50) {
                    for (int k = 0; k < 10 && nextEntityId < MAX_E; k++) {
                        double x = (rng.nextDouble() - 0.5) * 300.0;
                        double z = (rng.nextDouble() - 0.5) * 300.0;
                        int vd = 5 + rng.nextInt(7);
                        boolean spec = rng.nextBoolean();
                        int pid = core.addPlayer(x, z, vd, spec);
                        check(pid < MAX_P, "reused pid from free_list");
                        pAlive[pid] = true; px[pid] = x; pz[pid] = z; pvd[pid] = vd; pSpec[pid] = spec;
                        int id = nextEntityId++;
                        eAlive[id] = true; ex[id] = x; ey[id] = 64.0; ez[id] = z;
                        eRange[id] = 512; eSelfPid[id] = pid; eCustom[id] = true; eSpecOnly[id] = spec;
                        pOwnEntity[pid] = id;
                        int slot = core.addEntity(x, 64.0, z, 512, pid, true, spec);
                        eSlot[id] = slot; slotToId[slot] = id;
                        core.updateSingleEntity(slot, host);
                        core.updateSinglePlayer(pid, host);
                    }
                }

                core.tick(host);

                // Exhaustive brute-force vanilla oracle check on every (entity, player) pair
                for (int id = 0; id < nextEntityId; id++) {
                    if (!eAlive[id]) continue;
                    int ecx = ((int) Math.floor(ex[id])) >> 4;
                    int ecz = ((int) Math.floor(ez[id])) >> 4;
                    for (int pid = 0; pid < MAX_P; pid++) {
                        if (!pAlive[pid]) continue;
                        boolean expected;
                        if (eSelfPid[id] == pid) {
                            expected = false;
                        } else {
                            double d = Math.min(eRange[id], pvd[pid] * 16);
                            double dx = px[pid] - ex[id];
                            double dz = pz[pid] - ez[id];
                            boolean broadcast = !eCustom[id] || host.broadcastToPlayer(eSlot[id], pid);
                            expected = (dx * dx + dz * dz) <= d * d
                                && broadcast
                                && host.isChunkTracked(pid, ecx, ecz);
                        }
                        boolean actualBit = core.isSeen(eSlot[id], pid);
                        boolean actualMirror = seenMirror[id][pid];
                        if (actualBit != expected || actualMirror != expected) {
                            throw new AssertionError("BitsetTracker oracle mismatch (cyl=" + cylindrical
                                + " tick=" + tick + " id=" + id + " pid=" + pid + "): expected=" + expected
                                + " bit=" + actualBit + " mirror=" + actualMirror);
                        }
                    }
                }
            }
        }

        // Test 2: Dynamic stride scaling beyond 512 players (600 players -> stride >= 10 words)
        var big = new BitsetTrackerCore();
        final int BIG_P = 600;
        double[] bpx = new double[BIG_P], bpz = new double[BIG_P];
        for (int p = 0; p < BIG_P; p++) {
            bpx[p] = (p % 20) * 16.0;
            bpz[p] = (p / 20) * 16.0;
            int pid = big.addPlayer(bpx[p], bpz[p], 6, false);
            check(pid == p, "sequential pid " + p);
        }
        check(big.stride() >= 10 && big.activeWords() == 10, "dynamic stride for 600 players");
        boolean[][] bigSeen = new boolean[40][BIG_P];
        BitsetTrackerCore.Host bigHost = new BitsetTrackerCore.Host() {
            @Override public boolean isChunkTracked(int pid, int ecx, int ecz) { return true; }
            @Override public boolean broadcastToPlayer(int entitySlot, int pid) { return true; }
            @Override public void onSpawn(int entitySlot, int pid) { bigSeen[entitySlot][pid] = true; }
            @Override public void onDespawn(int entitySlot, int pid) { bigSeen[entitySlot][pid] = false; }
            @Override public void onSlotMoved(int oldSlot, int newSlot) {}
        };
        double[] bex = new double[40], bez = new double[40];
        int[] br = new int[40];
        for (int e = 0; e < 40; e++) {
            bex[e] = (e % 10) * 32.0 + 4.0;
            bez[e] = (e / 10) * 64.0 + 4.0;
            br[e] = (e % 3 == 0) ? 64 : (e % 3 == 1 ? 128 : 256);
            big.addEntity(bex[e], 64.0, bez[e], br[e], -1, false, false);
        }
        big.tick(bigHost);
        for (int e = 0; e < 40; e++) {
            for (int p = 0; p < BIG_P; p++) {
                double d = Math.min(br[e], 6 * 16);
                double dx = bpx[p] - bex[e], dz = bpz[p] - bez[e];
                boolean exp = (dx * dx + dz * dz) <= d * d;
                check(bigSeen[e][p] == exp && big.isSeen(e, p) == exp, "600-player oracle e=" + e + " p=" + p);
            }
        }
        // Remove players 512..599 and verify activeWords shrinks back cleanly
        for (int p = 512; p < BIG_P; p++) big.removePlayer(p, bigHost);
        check(big.activeWords() == 8 && big.playerCount() == 512, "activeWords shrinks on disconnect");
    }
}
