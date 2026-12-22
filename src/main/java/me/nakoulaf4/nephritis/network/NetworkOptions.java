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

    public static NetworkOptions read(Path directory, String conflict, boolean otherTracker) {
        return read(directory, conflict, otherTracker, false);
    }

    public static NetworkOptions read(Path directory, String conflict, boolean otherTracker, boolean otherLazySubmit) {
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
        boolean enabled = readable && flag(props, "enabled", true) && conflict == null;
        boolean nativeAccess = enabled && Runtime.version().feature() >= 22;
        int codec = nativeAccess ? switch (option(props, "codec", "vanilla")) {
            case "zstd" -> ZSTD;
            case "lz4" -> LZ4;
            default -> 0;
        } : 0;
        if (conflict != null) LOG.info("Yielding network hooks to {}", conflict);
        if (enabled && otherLazySubmit) LOG.info("Yielding lazy Netty submission to competing mod (keeping flush holds)");
        boolean compression = enabled && flag(props, "compression", true);
        boolean nativeZlib = nativeAccess && compression && flag(props, "nativeZlib", true);
        boolean flush = enabled && flag(props, "flush", true);
        boolean serialization = enabled && flag(props, "serialization", true);
        boolean deferWakeups = BUFFERED_SENDS && flush && !otherLazySubmit && flag(props, "deferWakeups", true);
        boolean phaseFlush = BUFFERED_SENDS && flush && (deferWakeups || otherLazySubmit) && flag(props, "phaseFlush", true);
        boolean particleFilter = enabled && CLIENT_PARTICLE_STATUS && flag(props, "particleFilter", true);
        boolean particleBackpressure = enabled && flag(props, "particleBackpressure", false);
        int backlogShedKb = clamp(integer(props, "backlogShedKilobytes", 256), 16, 16384);
        boolean coalesceBlocks = enabled && flag(props, "coalesceBlockUpdates", false);
        int blockThreshold = clamp(integer(props, "blockCoalesceThreshold", 512), 64, 16384);
        boolean thinMobVel = enabled && flag(props, "thinMobVelocity", false);
        int mobVelInterval = clamp(integer(props, "mobVelocityInterval", 10), 2, 60);
        boolean pacePushed = enabled && flag(props, "pacePushedMobs", false);
        int netThreads = 0;
        if (enabled) {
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
        boolean tracking = enabled && !otherTracker && flag(props, "tracking", true);
        boolean bitsetTracking = tracking && flag(props, "bitsetTracking", true);
        return new NetworkOptions(
            serialization, serialization && flag(props, "packedLongs", true),
            tracking, bitsetTracking,
            flush, flush && flag(props, "tickFlush", false),
            deferWakeups, phaseFlush,
            compression, nativeZlib,
            nativeAccess && flag(props, "encryption", false),
            enabled && flag(props, "batching", true), compression ? codec : 0,
            enabled && flag(props, "entityColumns", true),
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
