package me.nakoulaf4.nephritis.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Direct-ByteBuffer JNI bridge for the standalone Rust network codecs (Java 17/21/25).
 */
public final class NetworkNative {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisNetwork");
    static final int ZLIB = 1, ZSTD = 2, LZ4 = 3, UNZSTD = 4, UNLZ4 = 5;
    static final int ENCRYPT = 6, DECRYPT = 7, ENTITY_ZSTD = 8, ENTITY_LZ4 = 9;
    static final int CLASSIFIED_ZSTD = 10, CLASSIFIED_LZ4 = 11;
    static final int CHUNK_ZLIB = 12, CHUNK_ZSTD = 13, CHUNK_LZ4 = 14;
    private static final int PROBE = 0x4e500001;
    private static final ByteBuffer EMPTY = ByteBuffer.allocateDirect(0);
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    private static final boolean AVAILABLE = load();

    private NetworkNative() {}

    public static boolean available() {
        return AVAILABLE;
    }

    static int invoke(int op, ByteBuffer input, ByteBuffer output, ByteBuffer extra) {
        if (extra == null) extra = EMPTY;
        if (!AVAILABLE || input == null || output == null || !input.isDirect() || !output.isDirect()
            || output.isReadOnly() || !extra.isDirect() || extra.isReadOnly()) return -1;
        try {
            return callNative(
                op,
                input, input.position(), input.remaining(),
                output, output.position(), output.remaining(),
                extra, extra.position(), extra.remaining()
            );
        } catch (Throwable ex) {
            if (ex instanceof Error error && !(error instanceof LinkageError)) throw error;
            // Outbound callers have not consumed input or committed stream state yet.
            // A received negotiated frame cannot safely be reinterpreted as zlib.
            if (WARNED.compareAndSet(false, true)) LOG.warn("Network JNI call failed", ex);
            return -1;
        }
    }

    private static native int callNative(
        int op,
        ByteBuffer input, int inputPos, int inputLen,
        ByteBuffer output, int outputPos, int outputLen,
        ByteBuffer extra, int extraPos, int extraLen
    );

    private static boolean load() {
        try {
            String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String stem = os.startsWith("windows") ? "windows" : os.startsWith("linux") ? "linux"
                : os.startsWith("mac") ? "macos" : null;
            if (stem == null) return false;
            if (arch.equals("aarch64") || arch.equals("arm64")) stem += "-aarch64";
            else if (!arch.equals("amd64") && !arch.equals("x86_64")) return false;
            String name = System.mapLibraryName("nephritis_net");
            String resource = "/assets/nephritis/natives/" + stem + "/" + name;
            byte[] bytes;
            try (var in = NetworkNative.class.getResourceAsStream(resource)) {
                if (in == null) {
                    LOG.debug("No bundled {} for {}, using vanilla network codecs", name, stem);
                    return false;
                }
                bytes = in.readAllBytes();
            }
            Path path = extractLibrary(name, bytes);
            System.load(path.toAbsolutePath().toString());
            int version = callNative(0, EMPTY, 0, 0, EMPTY, 0, 0, EMPTY, 0, 0);
            if (version != PROBE) throw new IllegalStateException("Unexpected network ABI: " + version);
            LOG.debug("Nephritis network JNI ready ({})", stem);
            return true;
        } catch (Throwable ex) {
            if (ex instanceof VirtualMachineError error) throw error;
            LOG.warn("Network JNI unavailable, keeping vanilla codecs: {}", ex.toString());
            return false;
        }
    }

    private static Path extractLibrary(String name, byte[] bytes) throws IOException {
        String hash = sha256(bytes);
        String shortHash = hash.substring(0, 12);
        int dot = name.lastIndexOf('.');
        String prefix = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        Path dir = Path.of(System.getProperty("java.io.tmpdir"), "nephritis-net", "v1");
        Files.createDirectories(dir);
        Path target = dir.resolve(prefix + "-" + shortHash + ext);
        if (matches(target, bytes.length, hash)) return target;
        Path tmp = Files.createTempFile(dir, prefix + "-", ext + ".tmp");
        try {
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailure) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } catch (IOException moveFailure) {
            if (matches(target, bytes.length, hash)) return target;
            Path fallback = Files.createTempFile(dir, prefix + "-" + shortHash + "-", ext);
            Files.write(fallback, bytes);
            fallback.toFile().deleteOnExit();
            return fallback;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static boolean matches(Path path, int expectedLength, String expectedHash) throws IOException {
        return Files.isRegularFile(path)
            && Files.size(path) == expectedLength
            && expectedHash.equalsIgnoreCase(sha256(Files.readAllBytes(path)));
    }

    private static String sha256(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(Character.forDigit((b >>> 4) & 0xf, 16))
                .append(Character.forDigit(b & 0xf, 16));
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
