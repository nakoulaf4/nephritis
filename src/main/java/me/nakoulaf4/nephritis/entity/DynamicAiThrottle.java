package me.nakoulaf4.nephritis.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

public final class DynamicAiThrottle {
    private static final String ENABLED_PROP = "nephritis.entity.dab";
    private static final String START_DIST_PROP = "nephritis.entity.dab.startDistance";
    private static final String MAX_FREQ_PROP = "nephritis.entity.dab.maxTickFreq";
    private static final double ACTIVATION_DIST_MOD = 256.0D;

    private static volatile boolean enabled = readBoolean(ENABLED_PROP, false);
    private static volatile int startDistance = clampDist(Integer.getInteger(START_DIST_PROP, 24));
    private static volatile int maxTickFreq = clampFreq(Integer.getInteger(MAX_FREQ_PROP, 20));

    private static final AtomicLong skipped = new AtomicLong();
    private static final AtomicLong ticked = new AtomicLong();

    private DynamicAiThrottle() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static int getStartDistance() {
        return startDistance;
    }

    public static void setStartDistance(int blocks) {
        startDistance = clampDist(blocks);
    }

    public static int getMaxTickFreq() {
        return maxTickFreq;
    }

    public static void setMaxTickFreq(int ticks) {
        maxTickFreq = clampFreq(ticks);
    }

    public static boolean shouldSkipAi(Mob mob) {
        if (!enabled || mob == null) return false;
        if (!(mob.level() instanceof ServerLevel level)) return false;
        if (mob.tickCount < 20
            || mob.hurtTime > 0
            || mob.isVehicle()
            || mob.isPassenger()
            || mob.isLeashed()
            || mob instanceof EnderDragon
            || mob instanceof WitherBoss) {
            ticked.incrementAndGet();
            return false;
        }

        int sd = startDistance;
        double startDistSq = (double) sd * (double) sd;
        List<ServerPlayer> players = level.players();
        double minDistSq = Double.MAX_VALUE;
        double mx = mob.getX();
        double my = mob.getY();
        double mz = mob.getZ();
        for (int i = 0, n = players.size(); i < n; i++) {
            ServerPlayer p = players.get(i);
            if (p.isSpectator()) continue;
            double dx = p.getX() - mx;
            double dy = p.getY() - my;
            double dz = p.getZ() - mz;
            double d = dx * dx + dy * dy + dz * dz;
            if (d <= startDistSq) {
                ticked.incrementAndGet();
                return false;
            }
            if (d < minDistSq) minDistSq = d;
        }

        int maxFreq = maxTickFreq;
        int freq;
        if (minDistSq == Double.MAX_VALUE) {
            freq = maxFreq;
        } else {
            double excess = minDistSq - startDistSq;
            freq = 1 + (int) (excess / ACTIVATION_DIST_MOD);
            if (freq > maxFreq) freq = maxFreq;
        }
        if (freq <= 1 || ((mob.tickCount + mob.getId()) % freq) == 0) {
            ticked.incrementAndGet();
            return false;
        }
        skipped.incrementAndGet();
        return true;
    }

    public static String status() {
        long s = skipped.get();
        long t = ticked.get();
        long total = s + t;
        double rate = total == 0L ? 0.0D : (100.0D * s) / total;
        return (enabled ? "ON" : "OFF")
            + " startDist=" + startDistance
            + " maxFreq=" + maxTickFreq
            + " skipped=" + s + "/" + total
            + String.format(Locale.ROOT, " (%.1f%%)", rate);
    }

    private static int clampDist(int v) {
        return Math.max(12, Math.min(64, v));
    }

    private static int clampFreq(int v) {
        return Math.max(2, Math.min(40, v));
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
