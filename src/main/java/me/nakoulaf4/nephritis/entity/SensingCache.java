package me.nakoulaf4.nephritis.entity;

import java.util.concurrent.atomic.AtomicLong;

public final class SensingCache {
    private static final String ENABLED_PROP = "nephritis.sensing.cache";
    private static final String TTL_PROP = "nephritis.sensing.ttl";

    private static volatile boolean enabled = readBoolean(ENABLED_PROP, true);
    private static volatile int ttlTicks = clampTtl(Integer.getInteger(TTL_PROP, 6));

    private static final AtomicLong hits = new AtomicLong();
    private static final AtomicLong misses = new AtomicLong();
    private static final AtomicLong fastRays = new AtomicLong();

    private SensingCache() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static int getTtlTicks() {
        return ttlTicks;
    }

    public static void setTtlTicks(int ticks) {
        ttlTicks = clampTtl(ticks);
    }

    public static void recordHit() {
        hits.incrementAndGet();
    }

    public static void recordMiss() {
        misses.incrementAndGet();
    }

    public static void recordFastRay() {
        fastRays.incrementAndGet();
    }

    public static String status() {
        long h = hits.get();
        long m = misses.get();
        long total = h + m;
        double rate = total == 0L ? 0.0D : (100.0D * h) / total;
        return (enabled ? "ON" : "OFF")
            + " ttl=" + ttlTicks + "t"
            + " cacheHits=" + h + "/" + total
            + String.format(java.util.Locale.ROOT, " (%.1f%%)", rate)
            + " fastRay=" + fastRays.get();
    }

    private static int clampTtl(int v) {
        return Math.max(0, Math.min(20, v));
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
