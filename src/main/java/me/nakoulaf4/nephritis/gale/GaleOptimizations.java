package me.nakoulaf4.nephritis.gale;

public final class GaleOptimizations {
    private static final String ENABLED_PROP = "nephritis.gale.enabled";
    private static volatile boolean enabled = readBoolean(ENABLED_PROP, true);

    public static long TAG_BIT_HITS;
    public static long DESPAWN_FAST_HITS;
    public static long SPEED_FACTOR_SKIPS;
    public static long TARGET_RANGE_SKIPS;
    public static long EMPTY_EFFECTS_SKIPS;
    public static long ENDERMAN_CHUNK_GUARDS;
    public static long SECONDARY_POI_SKIPS;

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
            + " tagBitHits=" + TAG_BIT_HITS
            + " despawnFast=" + DESPAWN_FAST_HITS
            + " speedSkips=" + SPEED_FACTOR_SKIPS
            + " targetRangeSkips=" + TARGET_RANGE_SKIPS
            + " emptyEffectsSkips=" + EMPTY_EFFECTS_SKIPS
            + " secondaryPoiSkips=" + SECONDARY_POI_SKIPS
            + " endermanGuards=" + ENDERMAN_CHUNK_GUARDS;
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String v = System.getProperty(prop);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }
}
