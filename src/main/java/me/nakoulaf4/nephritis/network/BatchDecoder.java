package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.DecoderException;

import java.nio.ByteBuffer;

/** Client only. Vanilla frames go through the untouched decompressor. */
final class BatchDecoder extends ChannelInboundHandlerAdapter {
    private final ChannelHandlerContext decompressor;
    private final int codec;

    BatchDecoder(ChannelHandlerContext decompressor, int codec) {
        this.decompressor = decompressor;
        this.codec = codec;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (!(message instanceof ByteBuf frame) || frame.readableBytes() < 8
            || frame.getInt(frame.readerIndex()) != -1 || frame.getInt(frame.readerIndex() + 4) != BatchEncoder.MAGIC) {
            ctx.fireChannelRead(message);
            return;
        }
        ByteBuf output = null, table = null, contiguous = null;
        try {
            if (decompressor.isRemoved() || frame.readableBytes() <= BatchEncoder.HEADER + 1
                || frame.readableBytes() > BatchEncoder.MAX_BYTES) throw invalid();
            frame.skipBytes(8);
            int method = frame.readUnsignedByte();
            int count = frame.readUnsignedByte();
            int bytes = frame.readInt();
            if (method != codec || count < 1 || count > BatchEncoder.MAX_PACKETS
                || bytes < count * 2 || bytes > BatchEncoder.MAX_BYTES) throw invalid();
            output = ctx.alloc().directBuffer(bytes, bytes);
            table = ctx.alloc().directBuffer(count * 8, count * 8);
            ByteBuffer input;
            if (frame.isDirect() && frame.nioBufferCount() == 1)
                input = BufferViews.view(frame, frame.readerIndex(), frame.readableBytes());
            else {
                contiguous = ctx.alloc().directBuffer(frame.readableBytes());
                contiguous.writeBytes(frame);
                input = BufferViews.view(contiguous, 0, contiguous.readableBytes());
            }
            int op = codec == NetworkOptions.ZSTD ? NetworkNative.UNZSTD : NetworkNative.UNLZ4;
            int written = NetworkNative.invoke(op, input,
                BufferViews.view(output, 0, bytes), BufferViews.view(table, 0, count * 8));
            if (written != bytes) throw invalid();
            output.writerIndex(bytes);
            // A late mod may need to observe vanilla frames before decompression.
            // Each validated row already has at least one byte of length prefix.
            // Reuse its last byte for the vanilla raw-body marker on this local
            // path only. Keep any downstream handler in the original order.
            boolean direct = BatchEncoder.adjacent(ctx, decompressor);
            if (!direct) {
                for (int i = 0; i < count; i++) output.setByte(table.getInt(i * 4) - 1, 0);
            }
            for (int i = 0; i < count; i++) {
                int pos = table.getInt(i * 4);
                int len = table.getInt((count + i) * 4);
                if (direct) decompressor.fireChannelRead(output.retainedSlice(pos, len));
                else ctx.fireChannelRead(output.retainedSlice(pos - 1, len + 1));
            }
        } finally {
            if (contiguous != null) contiguous.release();
            if (output != null) output.release();
            if (table != null) table.release();
            frame.release();
        }
    }

    private static DecoderException invalid() {
        return new DecoderException("Invalid Nephritis network frame");
    }
}
