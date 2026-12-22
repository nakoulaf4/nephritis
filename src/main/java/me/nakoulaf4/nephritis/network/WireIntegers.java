package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;

/** Minecraft two's-complement VarInts, never ZigZag. */
public final class WireIntegers {
    private WireIntegers() {}

    public static int size(int value) {
        return (38 - Integer.numberOfLeadingZeros(value | 1)) / 7;
    }

    public static int size(long value) {
        return (70 - Long.numberOfLeadingZeros(value | 1L)) / 7;
    }

    public static ByteBuf write(ByteBuf out, int v) {
        if ((v & ~127) == 0) return out.writeByte(v);
        int pair = (v & 127) | 128 | ((v >>> 7 & 127) << 8);
        if ((v & ~16383) == 0) return out.writeShortLE(pair);
        pair |= 0x8000;
        if ((v & ~2097151) == 0) return out.writeMediumLE(pair | (v >>> 14 << 16));
        int word = pair | ((v >>> 14 & 127 | 128) << 16) | ((v >>> 21 & 127) << 24);
        if ((v & ~268435455) == 0) return out.writeIntLE(word);
        return out.writeIntLE(word | 0x80000000).writeByte(v >>> 28);
    }

    public static ByteBuf write(ByteBuf out, long value) {
        while ((value & ~0x0fff_ffffL) != 0) {
            int v = (int) value;
            out.writeIntLE(0x80808080 | (v & 127) | ((v >>> 7 & 127) << 8)
                | ((v >>> 14 & 127) << 16) | ((v >>> 21 & 127) << 24));
            value >>>= 28;
        }
        return write(out, (int) value);
    }
}
