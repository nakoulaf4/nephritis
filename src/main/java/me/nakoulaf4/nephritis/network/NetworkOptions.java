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
public record NetworkOptions(boolean serialization, boolean packedLongs, boolean tracking,
                             boolean flush, boolean tickFlush, boolean deferWakeups,
                             boolean compression, boolean nativeZlib, boolean encryption,
                             boolean batching, int codec, boolean entityColumns, boolean chunkCache) {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisNetwork");
    //? if >=1.21 {
    /*private static final boolean BUFFERED_SENDS = true;
    *///? } else {
    private static final boolean BUFFERED_SENDS = false;
    //? }
    public static final int ZSTD = 1, LZ4 = 2;
    private static final String DEFAULTS = """
        # Restart after editing. See docs/NETWORK.md.
        enabled=true
        serialization=true
        packedLongs=true
        tracking=true
        flush=true
        tickFlush=false
        deferWakeups=true
        compression=true
        nativeZlib=true
        encryption=false
        batching=true
        # vanilla, zstd or lz4. Both peers must select the same codec on a direct link.
        codec=vanilla
        entityColumns=true
        chunkCache=false
        """;

    public static NetworkOptions read(Path directory, String conflict, boolean otherTracker) {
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
        boolean compression = enabled && flag(props, "compression", true);
        boolean nativeZlib = nativeAccess && compression && flag(props, "nativeZlib", true);
        boolean flush = enabled && flag(props, "flush", true);
        boolean serialization = enabled && flag(props, "serialization", true);
        return new NetworkOptions(serialization, serialization && flag(props, "packedLongs", true),
            enabled && !otherTracker && flag(props, "tracking", true),
            flush, flush && flag(props, "tickFlush", false),
            BUFFERED_SENDS && flush && flag(props, "deferWakeups", true),
            compression, nativeZlib,
            nativeAccess && flag(props, "encryption", false),
            enabled && flag(props, "batching", true), compression ? codec : 0,
            enabled && flag(props, "entityColumns", true),
            compression && (nativeZlib || codec != 0) && flag(props, "chunkCache", false));
    }

    private static boolean flag(Properties props, String name, boolean fallback) {
        return Boolean.parseBoolean(option(props, name, Boolean.toString(fallback)));
    }

    private static String option(Properties props, String name, String fallback) {
        return System.getProperty("nephritis.network." + name, props.getProperty(name, fallback))
            .trim().toLowerCase(Locale.ROOT);
    }
}
