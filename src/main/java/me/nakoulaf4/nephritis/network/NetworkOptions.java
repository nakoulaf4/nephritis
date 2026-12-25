package me.nakoulaf4.nephritis.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Properties;

/** Restart-scoped so that a connection never changes protocol under a pending write. */
public record NetworkOptions(boolean serialization, boolean packedLongs, boolean tracking, boolean bitsetTracking,
                             boolean flush, boolean tickFlush, boolean deferWakeups, boolean phaseFlush,
                             boolean compression, boolean nativeZlib, boolean encryption,
                             boolean batching, int codec, boolean entityColumns, boolean chunkCache,
                             boolean particleFilter, boolean particleBackpressure, int backlogShedKilobytes,
                             boolean coalesceBlockUpdates, int blockCoalesceThreshold,
                             boolean thinMobVelocity, int mobVelocityInterval, boolean pacePushedMobs,
                             int networkThreads) {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisNetwork");
    //? if >=1.21 {
    /*private static final boolean BUFFERED_SENDS = true;
    *///? } else {
    private static final boolean BUFFERED_SENDS = false;
    //? }
    //? if >=1.21.4 {
    /*private static final boolean CLIENT_PARTICLE_STATUS = true;
    *///? } else {
    private static final boolean CLIENT_PARTICLE_STATUS = false;
    //? }
    public static final int ZSTD = 1, LZ4 = 2;
    private static final String DEFAULTS = """
        # Restart after editing. See docs/NETWORK.md.
        enabled=true
        serialization=true
        packedLongs=true
        tracking=true
        # 3-Tier BitsetSoA entity tracker (replaces O(E*P) ChunkMap scans; auto-yields to Moonrise/VMP/ServerCore).
        bitsetTracking=true
        flush=true
        tickFlush=false
        deferWakeups=true
        phaseFlush=true
        compression=true
        nativeZlib=true
        encryption=false
        batching=true
        # vanilla, zstd or lz4. Both peers must select the same codec on a direct link.
        codec=vanilla
        entityColumns=true
        chunkCache=false
        # Respect client ParticleStatus (DECREASED/MINIMAL) on 1.21.4+; ALL clients are untouched.
        particleFilter=true
        # Opt-in slow-link particle shedding (never triggers on healthy connections).
        particleBackpressure=false
        backlogShedKilobytes=256
        # Opt-in explosion/mass block-update chunk coalescing (Pulse GPL-3.0 adapted, ordered).
        coalesceBlockUpdates=false
        blockCoalesceThreshold=512
        # Opt-in crowded mob-pen traffic reducers (disabled by default to keep vanilla cadence).
        thinMobVelocity=false
        mobVelocityInterval=10
        pacePushedMobs=false
        # Adaptive Netty threads: auto (non-Windows low-core dedicated hosts), true, or false.
        networkThreadPerPlayer=auto
        networkThreads=0
        """;

    public record Yields(
        String pipelineCodecs,
        String varInt,
        String flush,
        String lazySubmit,
        String tracker,
        String eventLoop,
        String particles,
        String mobTraffic,
        String fullConflict
    ) {
        public static final Yields NONE = new Yields(null, null, null, null, null, null, null, null, null);

        public String summary() {
            var parts = new java.util.ArrayList<String>();
            if (fullConflict != null) parts.add("all=" + fullConflict);
            if (pipelineCodecs != null) parts.add("codecs=" + pipelineCodecs);
            if (varInt != null) parts.add("varInt=" + varInt);
            if (flush != null) parts.add("flush=" + flush);
            if (lazySubmit != null) parts.add("lazySubmit=" + lazySubmit);
            if (tracker != null) parts.add("tracker=" + tracker);
            if (eventLoop != null) parts.add("eventLoop=" + eventLoop);
            if (particles != null) parts.add("particles=" + particles);
            if (mobTraffic != null) parts.add("mobTraffic=" + mobTraffic);
            return String.join(", ", parts);
        }
    }

    public static NetworkOptions read(Path directory, String conflict, boolean otherTracker) {
        return read(directory, conflict, otherTracker, false);
    }

    public static NetworkOptions read(Path directory, String conflict, boolean otherTracker, boolean otherLazySubmit) {
        return read(directory, new Yields(
            null, null, null,
            otherLazySubmit ? "other" : null,
            otherTracker ? "other" : null,
            null, null, null,
            conflict
        ));
    }

    public static NetworkOptions read(Path directory, Yields yields) {
        if (yields == null) yields = Yields.NONE;
        Properties props = new Properties();
        boolean readable = true;
        try {
            Path config = directory.resolve("nephritis-network.properties");
            if (Files.notExists(config)) {
                Files.createDirectories(directory);
                Files.writeString(config, DEFAULTS, StandardOpenOption.CREATE_NEW);
            }
            try (var reader = Files.newBufferedReader(config)) {
                props.load(reader);
            }
        } catch (IOException | RuntimeException ex) {
            LOG.warn("Network configuration unavailable, leaving vanilla networking active", ex);
            readable = false;
        }
        boolean enabled = readable && flag(props, "enabled", true) && yields.fullConflict() == null;
        if (yields.fullConflict() != null) LOG.debug("Yielding network hooks to {}", yields.fullConflict());
        boolean allowCodecs = enabled && yields.pipelineCodecs() == null;
        boolean allowDirectBatch = allowCodecs && yields.flush() == null;
        int codec = allowDirectBatch ? switch (option(props, "codec", "vanilla")) {
            case "zstd" -> ZSTD;
            case "lz4" -> LZ4;
            default -> 0;
        } : 0;
        boolean compression = allowCodecs && flag(props, "compression", true);
        boolean nativeZlib = compression && flag(props, "nativeZlib", true);
        boolean flush = enabled && yields.flush() == null && flag(props, "flush", true);
        boolean baseSerialization = enabled && flag(props, "serialization", true);
        boolean serialization = baseSerialization && yields.varInt() == null;
        boolean packedLongs = baseSerialization && flag(props, "packedLongs", true);
        boolean deferWakeups = BUFFERED_SENDS && flush && yields.lazySubmit() == null && flag(props, "deferWakeups", true);
        boolean phaseFlush = BUFFERED_SENDS && flush && (deferWakeups || yields.lazySubmit() != null) && flag(props, "phaseFlush", true);
        boolean particleFilter = enabled && CLIENT_PARTICLE_STATUS && yields.particles() == null && flag(props, "particleFilter", true);
        boolean particleBackpressure = enabled && yields.particles() == null && flag(props, "particleBackpressure", false);
        int backlogShedKb = clamp(integer(props, "backlogShedKilobytes", 256), 16, 16384);
        boolean coalesceBlocks = enabled && flag(props, "coalesceBlockUpdates", false);
        int blockThreshold = clamp(integer(props, "blockCoalesceThreshold", 512), 64, 16384);
        boolean thinMobVel = enabled && yields.mobTraffic() == null && flag(props, "thinMobVelocity", false);
        int mobVelInterval = clamp(integer(props, "mobVelocityInterval", 10), 2, 60);
        boolean pacePushed = enabled && yields.mobTraffic() == null && flag(props, "pacePushedMobs", false);
        int netThreads = 0;
        if (enabled && yields.eventLoop() == null) {
            int explicit = integer(props, "networkThreads", 0);
            if (explicit > 0) {
                netThreads = clamp(explicit, 1, 64);
            } else {
                String mode = option(props, "networkThreadPerPlayer", "auto");
                netThreads = switch (mode) {
                    case "true", "on" -> -2; // forced per-player even on Windows
                    case "auto" -> -1;
                    default -> 0;
                };
            }
        }
        boolean tracking = enabled && yields.tracker() == null && flag(props, "tracking", true);
        boolean bitsetTracking = tracking && flag(props, "bitsetTracking", true);
        if (enabled) {
            String yieldSummary = yields.summary();
            if (!yieldSummary.isEmpty()) {
                LOG.debug("Surgical network compat: yielding [{}] while keeping non-conflicting network optimizations active", yieldSummary);
            }
        }
        return new NetworkOptions(
            serialization, packedLongs,
            tracking, bitsetTracking,
            flush, flush && flag(props, "tickFlush", false),
            deferWakeups, phaseFlush,
            compression, nativeZlib,
            allowCodecs && flag(props, "encryption", false),
            allowDirectBatch && flag(props, "batching", true), compression && allowDirectBatch ? codec : 0,
            allowDirectBatch && flag(props, "entityColumns", true),
            compression && (nativeZlib || codec != 0) && flag(props, "chunkCache", false),
            particleFilter, particleBackpressure, backlogShedKb,
            coalesceBlocks, blockThreshold,
            thinMobVel, mobVelInterval, pacePushed,
            netThreads
        );
    }

    private static boolean flag(Properties props, String name, boolean fallback) {
        return Boolean.parseBoolean(option(props, name, Boolean.toString(fallback)));
    }

    private static int integer(Properties props, String name, int fallback) {
        try {
            return Integer.parseInt(option(props, name, Integer.toString(fallback)));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String option(Properties props, String name, String fallback) {
        return System.getProperty("nephritis.network." + name, props.getProperty(name, fallback))
            .trim().toLowerCase(Locale.ROOT);
    }
}
