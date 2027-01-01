package me.nakoulaf4.nephritis.nativebridge;

import java.nio.ByteBuffer;

public final class RustJniNative {
    private RustJniNative() {}

    static void loadLibrary(String absolutePath) {
        System.load(absolutePath);
    }

    public static native void computeCramming(double[] request, double[] result, int count);

    public static native int aabbFilter(double[] planes, double[] query, int[] hits, int count);

    public static native int simdLevel();

    public static native int simdSelect(int requested);

    public static native long directBufferAddress(ByteBuffer buf);

    public static native int soaTickBatch(
        ByteBuffer hotBuf,
        ByteBuffer coldBuf,
        ByteBuffer gridBuf,
        ByteBuffer playersBuf,
        int count,
        int playerCount,
        int stride,
        int tableSize,
        int maxPlayers,
        float cellSize,
        float movePad,
        float sleepDistSq,
        int batchFlags
    );

    public static native int soaQueryAabb(
        ByteBuffer gridBuf,
        float minX,
        float minY,
        float minZ,
        float maxX,
        float maxY,
        float maxZ,
        int reqMask,
        int excMask,
        ByteBuffer hitsBuf,
        int hitsCap
    );

    public static native int soaQueryAabbPtr(
        long gridAddr,
        int gridCap,
        float minX,
        float minY,
        float minZ,
        float maxX,
        float maxY,
        float maxZ,
        int reqMask,
        int excMask,
        long hitsAddr,
        int hitsCap
    );
}
