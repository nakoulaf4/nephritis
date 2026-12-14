package me.nakoulaf4.nephritis.nativebridge;

public final class RustJniNative {
    private RustJniNative() {}

    static void loadLibrary(String absolutePath) {
        System.load(absolutePath);
    }

    public static native void computeCramming(double[] request, double[] result, int count);

    public static native void computeRedstoneBfs(double[] request, double[] result, int count);

    public static native int aabbFilter(double[] planes, double[] query, int[] hits, int count);

    public static native int simdLevel();

    public static native int simdSelect(int requested);
}
