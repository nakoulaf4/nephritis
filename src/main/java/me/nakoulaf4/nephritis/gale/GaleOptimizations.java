package me.nakoulaf4.nephritis.gale;

import java.util.concurrent.atomic.AtomicLong;

public final class GaleOptimizations {
    private static final String ENABLED_PROP = "nephritis.gale.enabled";
    private static volatile boolean enabled = readBoolean(ENABLED_PROP, true);

    public static final AtomicLong TAG_BIT_HITS = new AtomicLong();
    public static final AtomicLong DESPAWN_FAST_HITS = new AtomicLong();
    public static final AtomicLong SPEED_FACTOR_SKIPS = new AtomicLong();
    public static final AtomicLong TARGET_RANGE_SKIPS = new AtomicLong();
    public static final AtomicLong EMPTY_EFFECTS_SKIPS = new AtomicLong();
    public static final AtomicLong ENDERMAN_CHUNK_GUARDS = new AtomicLong();
    public static final AtomicLong SECONDARY_POI_SKIPS = new AtomicLong();

    private GaleOptimizations() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean hasExplicitProperty() {
        return System.getProperty(ENABLED_PROP) != null;
    }

    public static String status() {
        return (enabled ? "ON" : "OFF")
            + " tagBitHits=" + TAG_BIT_HITS.get()
            + " despawnFast=" + DESPAWN_FAST_HITS.get()
            + " speedSkips=" + SPEED_FACTOR_SKIPS.get()
            + " targetRangeSkips=" + TARGET_RANGE_SKIPS.get()
            + " emptyEffectsSkips=" + EMPTY_EFFECTS_SKIPS.get()
            + " secondaryPoiSkips=" + SECONDARY_POI_SKIPS.get()
            + " endermanGuards=" + ENDERMAN_CHUNK_GUARDS.get();
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String v = System.getProperty(prop);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }
}
