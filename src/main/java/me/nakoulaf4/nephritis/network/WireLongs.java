package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.UnpooledHeapByteBuf;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/** Fast path for Minecraft's pre-sized chunk section byte array. */
public final class WireLongs {
    private static final VarHandle BIG_ENDIAN = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);

    private WireLongs() {}

    public static boolean write(ByteBuf dst, long[] values, boolean lengthPrefix) {
        // Never bypass a decorator, a swapped view, a slice, or an allocation boundary.
        if (values.length < 32 || dst == null || dst.getClass() != UnpooledHeapByteBuf.class) return false;
        int prefix = lengthPrefix ? WireIntegers.size(values.length) : 0;
        if (values.length > ((dst.writableBytes() - prefix) >> 3)) return false;
        byte[] bytes = dst.array();
        if (lengthPrefix) WireIntegers.write(dst, values.length);
        int start = dst.writerIndex();
        int offset = dst.arrayOffset() + start;
        for (long value : values) {
            BIG_ENDIAN.set(bytes, offset, value);
            offset += Long.BYTES;
        }
        dst.writerIndex(start + values.length * Long.BYTES);
        return true;
    }
}
