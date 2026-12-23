package me.nakoulaf4.nephritis.explosion;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public final class ExplosionStats {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisExplosion");

    public static long rayRuns, allAirRuns, airPosRays, airTailRays, buildNanos;
    public static long seenFastA, seenFastB, seenExposureHits, seenFullCube;
    public static long seenMapQueries, seenMapBuilds, seenMapFree, seenMapCellSkips;
    public static long resolveDirect, resolveCalc;

    public static long verifiedExplosions, verifiedPositions, toBlowMismatches, rngMismatches;
    public static long verifiedSeen, seenMismatches;
    private static long lastReport;
    private static volatile boolean hooked;

    private ExplosionStats() {}

    private static void hook() {
        if (hooked) return;
        synchronized (ExplosionStats.class) {
            if (hooked) return;
            hooked = true;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> LOG.info(String.format(
                Locale.ROOT,
                "Nephritis explosion verify FINAL: %d explosions, %d toBlow positions, %d getSeenPercent checks -> toBlow mismatches %d, rng mismatches %d, getSeenPercent mismatches %d",
                verifiedExplosions, verifiedPositions, verifiedSeen, toBlowMismatches, rngMismatches, seenMismatches
            ))));
        }
    }

    public static void verifyExplosion(List<BlockPos> vanilla, List<BlockPos> ours, boolean rngSame,
                                       double x, double y, double z, float radius, String src) {
        hook();
        verifiedExplosions++;
        verifiedPositions += vanilla.size();
        if (!vanilla.equals(ours)) {
            toBlowMismatches++;
            boolean sameSet = new HashSet<>(vanilla).equals(new HashSet<>(ours));
            LOG.error(String.format(
                Locale.ROOT,
                "VERIFY MISMATCH toBlow at (%s, %s, %s) r=%s src=%s vanilla=%d ours=%d sameSet=%s",
                x, y, z, radius, src, vanilla.size(), ours.size(), sameSet
            ));
        }
        if (!rngSame) {
            rngMismatches++;
            LOG.error(String.format(
                Locale.ROOT,
                "VERIFY MISMATCH rng at (%s, %s, %s) r=%s src=%s",
                x, y, z, radius, src
            ));
        }
        report(false);
    }

    public static void verifySeen(float fast, float vanilla, String what, Entity e) {
        hook();
        verifiedSeen++;
        if (Float.floatToRawIntBits(fast) != Float.floatToRawIntBits(vanilla)) {
            seenMismatches++;
            LOG.error(
                "VERIFY MISMATCH {} entity={} at {} fast={} vanilla={}",
                what, e.getType(), e.position(), fast, vanilla
            );
        }
    }

    public static void report(boolean force) {
        if (force || verifiedExplosions - lastReport >= 100) {
            lastReport = verifiedExplosions;
            LOG.info(String.format(
                Locale.ROOT,
                "Nephritis explosion verify: %d explosions, %d toBlow positions, %d getSeenPercent checks -> toBlow mismatches %d, rng mismatches %d, getSeenPercent mismatches %d",
                verifiedExplosions, verifiedPositions, verifiedSeen, toBlowMismatches, rngMismatches, seenMismatches
            ));
        }
    }
}
