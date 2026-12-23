package me.nakoulaf4.nephritis.explosion;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.Locale;

public final class ExplosionOptimizer {
    public enum Mode {
        VANILLA,
        FAST,
        VERIFY
    }

    private static final String ENABLED_PROP = "nephritis.explosion.enabled";
    private static final String VERIFY_PROP = "nephritis.explosion.verify";

    private static volatile Mode mode = initMode();
    public static volatile boolean seenCache = readFlag("nephritis.explosion.seenCache", "optitnt.seenCache", true);
    public static volatile boolean fastSeen = readFlag("nephritis.explosion.fastSeen", "optitnt.fastSeen", true);
    public static volatile boolean exposureCache = readFlag("nephritis.explosion.exposureCache", "optitnt.exposureCache", true);
    public static volatile boolean fastAirLoop = readFlag("nephritis.explosion.fastAirLoop", "optitnt.fastAirLoop", true);
    public static volatile boolean colliderMap = readFlag("nephritis.explosion.colliderMap", "optitnt.colliderMap", true);
    public static final boolean strictOrder = true;
    public static final boolean directResistance = false;

    private ExplosionOptimizer() {}

    private static Mode initMode() {
        if (Boolean.getBoolean(VERIFY_PROP) || Boolean.getBoolean("optitnt.verify")) {
            return Mode.VERIFY;
        }
        if (Boolean.getBoolean("optitnt.disable") || "false".equalsIgnoreCase(System.getProperty(ENABLED_PROP))) {
            return Mode.VANILLA;
        }
        return Mode.FAST;
    }

    private static boolean readFlag(String primary, String alias, boolean def) {
        String v = System.getProperty(primary);
        if (v == null) v = System.getProperty(alias);
        if (v == null) return def;
        return !"false".equalsIgnoreCase(v.trim());
    }

    public static Mode mode() {
        return mode;
    }

    public static boolean isEnabled() {
        return mode != Mode.VANILLA;
    }

    public static void setEnabled(boolean enabled) {
        if (!enabled) {
            mode = Mode.VANILLA;
        } else if (mode == Mode.VANILLA) {
            mode = Mode.FAST;
        }
    }

    public static boolean isVerify() {
        return mode == Mode.VERIFY;
    }

    public static void setVerify(boolean verify) {
        mode = verify ? Mode.VERIFY : Mode.FAST;
    }

    public static boolean hasExplicitProperty() {
        return System.getProperty(ENABLED_PROP) != null
            || System.getProperty(VERIFY_PROP) != null
            || System.getProperty("optitnt.disable") != null
            || System.getProperty("optitnt.verify") != null;
    }

    public static int minY(Level level) {
        //? if >=1.21.4 {
        /*return level.getMinY();
        *///? } else {
        return level.getMinBuildHeight();
        //? }
    }

    public static int maxYExclusive(Level level) {
        //? if >=1.21.4 {
        /*return level.getMaxY() + 1;
        *///? } else {
        return level.getMaxBuildHeight();
        //? }
    }

    public static boolean isDebug(Level level) {
        return level.isDebug();
    }

    public static boolean isServerThread(Level level) {
        if (!(level instanceof ServerLevel sl)) return false;
        MinecraftServer server = sl.getServer();
        return server != null && server.getRunningThread() == Thread.currentThread();
    }

    public static void clearCaches() {
        ExplosionSeenCache.clear();
        ExplosionSeenFast.clearCache();
        ExplosionColliderMap.clearCache();
        ExplosionLithiumBridge.clearCache();
    }

    public static String status() {
        Mode m = mode;
        String base = (m == Mode.VANILLA ? "OFF" : (m == Mode.VERIFY ? "VERIFY" : "ON"))
            + (ExplosionLithiumBridge.isWired() ? " [lithiumBridge=ON]" : "")
            + " rays=" + ExplosionStats.rayRuns
            + " (allAir=" + ExplosionStats.allAirRuns + ")"
            + " seenFast=" + (ExplosionStats.seenFastA + ExplosionStats.seenFastB)
            + " (regionFree=" + ExplosionStats.seenFastA
            + ", exposureHits=" + ExplosionStats.seenExposureHits
            + ", colliderMap=" + ExplosionStats.seenMapFree + "/" + ExplosionStats.seenMapQueries + ")";
        if (m == Mode.VERIFY || ExplosionStats.verifiedExplosions > 0 || ExplosionStats.verifiedSeen > 0) {
            base += String.format(
                Locale.ROOT,
                " verify=[explosions=%d, seen=%d, mismatches=%d/%d/%d]",
                ExplosionStats.verifiedExplosions,
                ExplosionStats.verifiedSeen,
                ExplosionStats.toBlowMismatches,
                ExplosionStats.rngMismatches,
                ExplosionStats.seenMismatches
            );
        }
        return base;
    }
}
