package me.nakoulaf4.nephritis.nativebridge;

import one.nalim.Link;

public final class RustSimdNative {
    private RustSimdNative() {}

    @Link(name = "nephritis_aabb_filter")
    public static native int filter(double[] planes, double[] query, int[] hits, int count);

    @Link(name = "nephritis_simd_level")
    public static native int level();

    @Link(name = "nephritis_simd_select")
    public static native int select(int requested);
}
