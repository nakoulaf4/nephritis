package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;

import java.nio.ByteBuffer;
import java.util.zip.Deflater;

public final class ZlibEncoder {
    public static final int LARGE = 8192;
    private ZlibEncoder() {}

    /** False leaves both indices untouched and lets the original encoder run. */
    public static boolean encode(ByteBuf src, ByteBuf dst, Deflater deflater, int threshold, boolean nativeZlib,
                                 boolean cacheChunk) {
        int n = src.readableBytes();
        if (n < threshold || n == 0 || n > 8 * 1024 * 1024
                || src.nioBufferCount() != 1 || dst.nioBufferCount() != 1) return false;
        int start = dst.writerIndex();
        ByteBuffer input = BufferViews.view(src, src.readerIndex(), n);
        WireIntegers.write(dst, n);
        int capacity = n + (n >>> 6) + 128;
        if (nativeZlib && n >= LARGE && src.isDirect() && dst.isDirect()
                && dst.maxWritableBytes() >= capacity && NetworkNative.available()) {
            dst.ensureWritable(capacity);
            int result = NetworkNative.invoke(cacheChunk ? NetworkNative.CHUNK_ZLIB : NetworkNative.ZLIB, input,
                BufferViews.view(dst, dst.writerIndex(), capacity), null);
            if (result > 0 && result <= capacity) {
                dst.writerIndex(dst.writerIndex() + result);
                src.skipBytes(n);
                return true;
            }
        }

        try {
            deflater.setInput(input);
            deflater.finish();
            while (!deflater.finished()) {
                if (!dst.isWritable()) dst.ensureWritable(Math.min(n, LARGE));
                int written = deflater.deflate(BufferViews.view(dst, dst.writerIndex(), dst.writableBytes()));
                if (written == 0 && !deflater.finished()) {
                    dst.writerIndex(start);
                    return false;
                }
                dst.writerIndex(dst.writerIndex() + written);
            }
            src.skipBytes(n);
            return true;
        } finally {
            deflater.reset();
        }
    }
}
