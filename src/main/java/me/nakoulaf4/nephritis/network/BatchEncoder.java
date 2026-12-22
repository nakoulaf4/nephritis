package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import org.slf4j.LoggerFactory;

import java.nio.channels.ClosedChannelException;
import java.util.ArrayDeque;
import java.util.Arrays;

/** Owns encoded buffers until their shared flush, never live Minecraft packet objects. */
final class BatchEncoder extends ChannelDuplexHandler {
    enum Columns { DISABLED, CLASSIFIED, PROTOCOL_775 }
    // Canonical VarInt -1, invalid as a vanilla uncompressed length.
    static final int MAGIC = 0x0f4e5001;
    static final int HEADER = 14, MAX_BYTES = 512 * 1024, MAX_PACKETS = 128;
    private final ByteBuf[] buffers = new ByteBuf[MAX_PACKETS];
    private final ChannelPromise[] promises = new ChannelPromise[MAX_PACKETS];
    private final ChannelHandlerContext compressor;
    private final FlushGate gate;
    private final int codec, normalOp, entityOp, chunkOp;
    private final boolean batch;
    private int count, bytes, chunks, entities;
    private boolean disabled;
    private boolean forwarding;
    private ArrayDeque<Pending> nested;

    private record Pending(Object message, ChannelPromise promise, int kind) {}

    BatchEncoder(ChannelHandlerContext compressor, FlushGate gate, int codec, boolean batch, Columns columns,
                 boolean cache) {
        this.compressor = compressor;
        this.gate = gate;
        this.codec = codec;
        this.batch = batch;
        boolean zstd = codec == NetworkOptions.ZSTD;
        normalOp = zstd ? NetworkNative.ZSTD : NetworkNative.LZ4;
        chunkOp = !cache ? normalOp : zstd ? NetworkNative.CHUNK_ZSTD : NetworkNative.CHUNK_LZ4;
        entityOp = switch (columns) {
            case DISABLED -> normalOp;
            case CLASSIFIED -> zstd ? NetworkNative.CLASSIFIED_ZSTD : NetworkNative.CLASSIFIED_LZ4;
            case PROTOCOL_775 -> zstd ? NetworkNative.ENTITY_ZSTD : NetworkNative.ENTITY_LZ4;
        };
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        submit(ctx, message, promise);
    }

    @Override public void flush(ChannelHandlerContext ctx) {
        submit(ctx, null, null);
    }

    // A synchronous downstream completion can send another packet while we are
    // still handing off earlier rows. Queue only those reentrant calls. A null
    // message records the exact position of a flush in this channel's FIFO.
    private void submit(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (forwarding) {
            if (nested == null) nested = new ArrayDeque<>();
            nested.addLast(new Pending(message, promise, gate.writing));
            return;
        }
        forwarding = true;
        int previous = gate.writing;
        try {
            forward(ctx, message, promise);
            if (nested != null) {
                Pending next;
                while ((next = nested.pollFirst()) != null) {
                    gate.writing = next.kind();
                    forward(ctx, next.message(), next.promise());
                }
            }
        } finally {
            gate.writing = previous;
            forwarding = false;
        }
    }

    private void forward(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (message == null) {
            drain(ctx);
            ctx.flush();
            return;
        }
        int kind = gate.writing;
        if (disabled || ctx.isRemoved() || kind == FlushGate.OTHER || !(message instanceof ByteBuf buf) || !buf.isReadable()
                || buf.readableBytes() > MAX_BYTES - 3 || compressor.isRemoved()
                || !ctx.channel().isWritable()) {
            drain(ctx);
            ctx.write(message, promise);
            return;
        }
        if (!promise.setUncancellable()) {
            buf.release();
            return;
        }
        int n = buf.readableBytes();
        int added = n + WireIntegers.size(n);
        if (bytes + added > MAX_BYTES) drain(ctx);
        buffers[count] = buf;
        promises[count++] = promise;
        bytes += added;
        if (kind == FlushGate.CHUNK) chunks++;
        else if (kind == FlushGate.ENTITY) entities++;
        if (!batch || count == MAX_PACKETS || chunks == 32) drain(ctx);
    }

    private void drain(ChannelHandlerContext ctx) {
        int size = count;
        if (size == 0) return;
        ByteBuf frame = null;
        if (!disabled && !compressor.isRemoved() && (size > 1 ? bytes >= 128 : bytes >= ZlibEncoder.LARGE)) {
            // A mod may insert its own byte handler after negotiation. Never bypass it.
            if (adjacent(compressor, ctx)) {
                try {
                    frame = encode(ctx);
                    if (frame != null && size > 1 && chunks == 0) NetworkMetrics.recordSmallBatch();
                } catch (RuntimeException failure) {
                    disabled = true;
                    LoggerFactory.getLogger("NephritisNetwork").warn(
                        "Returning this connection to vanilla compression", failure);
                }
            }
        }
        if (frame == null) {
            // Clear ownership before writes. A downstream handler may complete a
            // promise synchronously and its listener may re-enter this handler.
            if (size == 1) {
                ByteBuf buf = buffers[0];
                ChannelPromise promise = promises[0];
                clear(1);
                ctx.write(buf, promise);
            } else {
                ByteBuf[] raw = Arrays.copyOf(buffers, size);
                ChannelPromise[] pending = Arrays.copyOf(promises, size);
                clear(size);
                for (int i = 0; i < size; i++) ctx.write(raw[i], pending[i]);
            }
            return;
        }
        ChannelPromise[] completed = Arrays.copyOf(promises, size);
        for (int i = 0; i < size; i++) buffers[i].release();
        clear(size);
        ChannelPromise aggregate = ctx.newPromise();
        aggregate.addListener(f -> {
            for (ChannelPromise target : completed) {
                if (f.isSuccess()) {
                    if (!target.isVoid()) target.trySuccess();
                } else target.tryFailure(f.cause());
            }
        });
        // Skip only the adjacent vanilla zlib encoder. The original frame length,
        // encryption and socket handlers still run in their original order.
        compressor.write(frame, aggregate);
    }

    static boolean adjacent(ChannelHandlerContext first, ChannelHandlerContext second) {
        var names = first.pipeline().names();
        int i = names.indexOf(first.name());
        return i >= 0 && i + 1 < names.size() && second.name().equals(names.get(i + 1));
    }

    private ByteBuf encode(ChannelHandlerContext ctx) {
        ByteBuf raw = ctx.alloc().directBuffer(bytes, bytes);
        ByteBuf result = null;
        try {
            for (int i = 0; i < count; i++) {
                ByteBuf b = buffers[i];
                WireIntegers.write(raw, b.readableBytes());
                raw.writeBytes(b, b.readerIndex(), b.readableBytes());
            }
            // lz4_flex requires 110% + 20 even for a highly compressible input.
            int capacity = bytes + (codec == NetworkOptions.LZ4 ? bytes / 10 : bytes >>> 6) + 128;
            result = ctx.alloc().directBuffer(HEADER + capacity);
            result.writeInt(-1).writeInt(MAGIC).writeByte(codec).writeByte(count).writeInt(bytes);
            int op = chunks == count ? chunkOp : entities == count && count >= 16 ? entityOp : normalOp;
            int written = NetworkNative.invoke(op, BufferViews.view(raw, 0, bytes),
                BufferViews.view(result, HEADER, capacity), null);
            if (written <= 0 || HEADER + written >= bytes) return null;
            result.writerIndex(HEADER + written);
            ByteBuf transfer = result;
            result = null;
            return transfer;
        } finally {
            raw.release();
            if (result != null) result.release();
        }
    }

    private void clear(int n) {
        Arrays.fill(buffers, 0, n, null);
        Arrays.fill(promises, 0, n, null);
        count = chunks = entities = bytes = 0;
    }

    private void abandon() {
        if (count == 0) return;
        ClosedChannelException closed = new ClosedChannelException();
        ChannelPromise[] pending = Arrays.copyOf(promises, count);
        for (int i = 0; i < count; i++) buffers[i].release();
        clear(count);
        for (ChannelPromise promise : pending) promise.tryFailure(closed);
    }

    @Override public void close(ChannelHandlerContext ctx, ChannelPromise promise) {
        abandon();
        ctx.close(promise);
    }

    @Override public void channelInactive(ChannelHandlerContext ctx) {
        abandon();
        ctx.fireChannelInactive();
    }

    @Override public void handlerRemoved(ChannelHandlerContext ctx) {
        if (ctx.channel().isActive()) drain(ctx);
        else abandon();
    }
}
