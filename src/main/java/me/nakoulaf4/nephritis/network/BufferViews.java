package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;

import java.nio.ByteBuffer;

final class BufferViews {
    private BufferViews() {}

    /**
     * Synchronous access only. The Netty encoder owns its contiguous scratch
     * buffers until it returns. Retained, derived and read-only inputs get a
     * private view so other consumers' NIO positions are never modified.
     */
    static ByteBuffer view(ByteBuf buf, int index, int length) {
        return buf.unwrap() == null && buf.refCnt() == 1 && !buf.isReadOnly()
            ? buf.internalNioBuffer(index, length)
            : buf.nioBuffer(index, length);
    }
}
