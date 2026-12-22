package me.nakoulaf4.nephritis.network;

import java.util.concurrent.atomic.LongAdder;

/** Lightweight diagnostic counters for /nephritis network. Zero allocations on updates. */
public final class NetworkMetrics {
    private static final LongAdder DEFERRED_WAKEUPS = new LongAdder();
    private static final LongAdder PHASE_HOLDS = new LongAdder();
    private static final LongAdder PHASE_FLUSHES = new LongAdder();
    private static final LongAdder PARTICLES_FILTERED = new LongAdder();
    private static final LongAdder PARTICLES_SHED = new LongAdder();
    private static final LongAdder BLOCKS_COALESCED = new LongAdder();
    private static final LongAdder CHUNKS_COALESCED = new LongAdder();
    private static final LongAdder MOB_VELOCITIES_THINNED = new LongAdder();
    private static final LongAdder MOB_PUSHES_PACED = new LongAdder();
    private static final LongAdder SMALL_BATCHES = new LongAdder();
    private static final LongAdder BITSET_TICKS = new LongAdder();
    private static final LongAdder BITSET_SPAWNS = new LongAdder();
    private static final LongAdder BITSET_DESPAWNS = new LongAdder();

    private NetworkMetrics() {}

    public static void recordDeferredWakeup() { DEFERRED_WAKEUPS.increment(); }
    public static void recordPhaseHold() { PHASE_HOLDS.increment(); }
    public static void recordPhaseFlush() { PHASE_FLUSHES.increment(); }
    public static void recordParticleFiltered() { PARTICLES_FILTERED.increment(); }
    public static void recordParticleShed() { PARTICLES_SHED.increment(); }
    public static void recordBlocksCoalesced(int blocks) {
        BLOCKS_COALESCED.add(blocks);
        CHUNKS_COALESCED.increment();
    }
    public static void recordMobVelocityThinned() { MOB_VELOCITIES_THINNED.increment(); }
    public static void recordMobPushPaced() { MOB_PUSHES_PACED.increment(); }
    public static void recordSmallBatch() { SMALL_BATCHES.increment(); }
    public static void recordBitsetTick() { BITSET_TICKS.increment(); }
    public static void recordBitsetSpawn() { BITSET_SPAWNS.increment(); }
    public static void recordBitsetDespawn() { BITSET_DESPAWNS.increment(); }

    public static long deferredWakeups() { return DEFERRED_WAKEUPS.sum(); }
    public static long phaseHolds() { return PHASE_HOLDS.sum(); }
    public static long phaseFlushes() { return PHASE_FLUSHES.sum(); }
    public static long particlesFiltered() { return PARTICLES_FILTERED.sum(); }
    public static long particlesShed() { return PARTICLES_SHED.sum(); }
    public static long blocksCoalesced() { return BLOCKS_COALESCED.sum(); }
    public static long chunksCoalesced() { return CHUNKS_COALESCED.sum(); }
    public static long mobVelocitiesThinned() { return MOB_VELOCITIES_THINNED.sum(); }
    public static long mobPushesPaced() { return MOB_PUSHES_PACED.sum(); }
    public static long smallBatches() { return SMALL_BATCHES.sum(); }
    public static long bitsetTicks() { return BITSET_TICKS.sum(); }
    public static long bitsetSpawns() { return BITSET_SPAWNS.sum(); }
    public static long bitsetDespawns() { return BITSET_DESPAWNS.sum(); }

    public static void reset() {
        DEFERRED_WAKEUPS.reset();
        PHASE_HOLDS.reset();
        PHASE_FLUSHES.reset();
        PARTICLES_FILTERED.reset();
        PARTICLES_SHED.reset();
        BLOCKS_COALESCED.reset();
        CHUNKS_COALESCED.reset();
        MOB_VELOCITIES_THINNED.reset();
        MOB_PUSHES_PACED.reset();
        SMALL_BATCHES.reset();
        BITSET_TICKS.reset();
        BITSET_SPAWNS.reset();
        BITSET_DESPAWNS.reset();
    }

    public static String summary(NetworkOptions opts) {
        return "Nephritis Network: deferWakeups=" + opts.deferWakeups()
            + " (saved=" + deferredWakeups() + ")"
            + ", phaseFlush=" + opts.phaseFlush()
            + " (holds=" + phaseHolds() + ", flushes=" + phaseFlushes() + ")"
            + ", bitsetTracking=" + opts.bitsetTracking()
            + " (ticks=" + bitsetTicks() + ", spawns=" + bitsetSpawns() + ", despawns=" + bitsetDespawns() + ")"
            + ", particleFilter=" + opts.particleFilter()
            + " (filtered=" + particlesFiltered() + ")"
            + ", particleBackpressure=" + opts.particleBackpressure()
            + " (shed=" + particlesShed() + ")"
            + ", coalesceBlocks=" + opts.coalesceBlockUpdates()
            + " (chunks=" + chunksCoalesced() + ", blocks=" + blocksCoalesced() + ")"
            + ", mobOpts=[vel=" + opts.thinMobVelocity() + "(" + mobVelocitiesThinned()
            + "), push=" + opts.pacePushedMobs() + "(" + mobPushesPaced() + ")]"
            + ", smallBatches=" + smallBatches()
            + ", netThreads=" + NetworkEventLoops.activeSummary();
    }
}
