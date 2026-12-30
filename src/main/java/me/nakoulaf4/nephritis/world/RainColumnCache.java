package me.nakoulaf4.nephritis.world;

import it.unimi.dsi.fastutil.HashCommon;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.Arrays;

/**
 * Per-server-thread direct-mapped cache for Level.isRainingAt(BlockPos).
 * Eliminates repeated BiomeManager.getBiome + LightEngine.getLightValue + Heightmap
 * lookups across thousands of entities standing in the same rainy columns while
 * invalidating immediately on any block edit (ChangeLog) and refreshing every 4 ticks.
 */
public final class RainColumnCache {
    private static final int SIZE = 4096;
    private static final int MASK = SIZE - 1;
    private static final long TTL_TICKS = 4L;
    private static final long EDIT_COOLDOWN_TICKS = 2L;

    private static final long[] KEYS = new long[SIZE];
    private static final byte[] VALS = new byte[SIZE];
    private static final int[] GENS = new int[SIZE];

    private static Level lastLevel;
    private static long lastLogHead = Long.MIN_VALUE;
    private static long genTick = Long.MIN_VALUE;
    private static long cooldownUntil = Long.MIN_VALUE;
    private static int gen = 1;

    private RainColumnCache() {}

    public static boolean isRainingAt(Level level, BlockPos pos) {
        if (!level.isRaining()) return false;
        if (!ServerTickClock.isCurrentServerLevel(level) || !(level instanceof ChangeLogHolder clh)) {
            return level.isRainingAt(pos);
        }
        long now = ServerTickClock.currentGameTimeUnsafe();
        long head = clh.nephritis$pathChangeLog().head();
        if (level != lastLevel) {
            bumpGen();
            lastLevel = level;
            lastLogHead = head;
            genTick = now;
            cooldownUntil = Long.MIN_VALUE;
        } else if (head != lastLogHead) {
            bumpGen();
            lastLogHead = head;
            genTick = now;
            cooldownUntil = now + EDIT_COOLDOWN_TICKS;
            return level.isRainingAt(pos);
        } else if (now < cooldownUntil) {
            return level.isRainingAt(pos);
        } else if (now < genTick || now - genTick >= TTL_TICKS) {
            bumpGen();
            genTick = now;
        }

        long key = pos.asLong();
        int slot = (int) HashCommon.mix(key) & MASK;
        int g = gen;
        if (GENS[slot] == g && KEYS[slot] == key) {
            return VALS[slot] != 0;
        }
        boolean raining = level.isRainingAt(pos);
        KEYS[slot] = key;
        VALS[slot] = (byte) (raining ? 1 : 0);
        GENS[slot] = g;
        return raining;
    }

    private static void bumpGen() {
        if (++gen == 0) {
            Arrays.fill(GENS, 0);
            gen = 1;
        }
    }
}
