package me.nakoulaf4.nephritis.nativebridge;

import me.nakoulaf4.nephritis.Nephritis;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Objects;

public final class NativeBridge {
    private static volatile boolean initialized;
    private static volatile boolean available;
    private static volatile boolean attempted;
    private static volatile String nativeResource = "none";
    private static volatile String nativeSha256 = "n/a";
    private static volatile boolean aabbAvailable;
    private static volatile String aabbKernel = "unavailable";
    private static volatile boolean soaAvailable;

    private static final String[] SIMD_LEVELS = {"scalar", "sse2", "avx2", "avx512"};

    private NativeBridge() {}

    public static boolean isAvailable() {
        ensureInitialized();
        return available;
    }

    public static String transportName() {
        return available ? "jni" : "none";
    }

    public static String backendName() {
        return available ? "JNI/RUST" : "JAVA";
    }

    public static void initialize() {
        ensureInitialized();
    }

    public static String nativeDescription() {
        return nativeResource + " sha256=" + nativeSha256;
    }

    public static String peekStatus() {
        if (available) return "available";
        if (attempted) return "unavailable";
        String requested = System.getProperty("nephritis.native.backend", "auto").toLowerCase(Locale.ROOT);
        if ("java".equals(requested) || "none".equals(requested) || "off".equals(requested)) {
            return "disabled";
        }
        return "jni-ready";
    }

    public static void compute(double[] request, double[] result, int count) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(result, "result");
        if (request == result) {
            throw new IllegalArgumentException("cramming request and result must be distinct arrays");
        }
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0: " + count);
        }
        if ((long) count * 8L > request.length || (long) count * 4L > result.length) {
            throw new IllegalArgumentException("cramming buffers too small for count=" + count);
        }
        ensureInitialized();
        if (!available) {
            throw new IllegalStateException("Nephritis native backend is unavailable");
        }
        if (count == 0) {
            return;
        }
        try {
            RustJniNative.computeCramming(request, result, count);
        } catch (Throwable t) {
            disable("native cramming kernel failed; disabling native backend", t);
            throw t;
        }
    }

    public static boolean isAabbAvailable() {
        ensureInitialized();
        return available && aabbAvailable;
    }

    public static String aabbKernel() {
        return (available && aabbAvailable) ? aabbKernel : "unavailable";
    }

    public static boolean isSoaAvailable() {
        ensureInitialized();
        return available && soaAvailable;
    }

    public static long directBufferAddress(ByteBuffer buf) {
        ensureInitialized();
        if (!available || !soaAvailable || buf == null || !buf.isDirect()) {
            return 0L;
        }
        try {
            return RustJniNative.directBufferAddress(buf);
        } catch (Throwable t) {
            soaAvailable = false;
            return 0L;
        }
    }

    public static int soaTickBatch(
        ByteBuffer hotBuf,
        ByteBuffer coldBuf,
        ByteBuffer gridBuf,
        ByteBuffer playersBuf,
        int count,
        int playerCount,
        int stride,
        int tableSize,
        int maxPlayers,
        float cellSize,
        float movePad,
        float sleepDistSq,
        int batchFlags
    ) {
        ensureInitialized();
        if (!available || !soaAvailable) {
            return -100;
        }
        try {
            return RustJniNative.soaTickBatch(
                hotBuf, coldBuf, gridBuf, playersBuf,
                count, playerCount, stride, tableSize, maxPlayers,
                cellSize, movePad, sleepDistSq, batchFlags
            );
        } catch (Throwable t) {
            soaAvailable = false;
            Nephritis.LOGGER.warn("Native SoA tick batch failed; switching SoA to Java fallback.", t);
            return -101;
        }
    }

    public static int soaQueryAabb(
        ByteBuffer gridBuf,
        float minX, float minY, float minZ,
        float maxX, float maxY, float maxZ,
        int reqMask, int excMask,
        ByteBuffer hitsBuf, int hitsCap
    ) {
        if (!available || !soaAvailable) {
            return -1;
        }
        try {
            return RustJniNative.soaQueryAabb(
                gridBuf, minX, minY, minZ, maxX, maxY, maxZ,
                reqMask, excMask, hitsBuf, hitsCap
            );
        } catch (Throwable t) {
            soaAvailable = false;
            Nephritis.LOGGER.warn("Native SoA AABB query failed; switching SoA to Java fallback.", t);
            return -1;
        }
    }

    public static int soaQueryAabbPtr(
        long gridAddr, int gridCap,
        float minX, float minY, float minZ,
        float maxX, float maxY, float maxZ,
        int reqMask, int excMask,
        long hitsAddr, int hitsCap
    ) {
        if (!available || !soaAvailable) {
            return -1;
        }
        try {
            return RustJniNative.soaQueryAabbPtr(
                gridAddr, gridCap, minX, minY, minZ, maxX, maxY, maxZ,
                reqMask, excMask, hitsAddr, hitsCap
            );
        } catch (UnsatisfiedLinkError e) {
            return -2;
        } catch (Throwable t) {
            soaAvailable = false;
            Nephritis.LOGGER.warn("Native SoA AABB pointer query failed; switching SoA to Java fallback.", t);
            return -1;
        }
    }

    public static int aabbFilter(double[] planes, double[] query, int[] hits, int count) {
        ensureInitialized();
        if (!available || !aabbAvailable) {
            return -1;
        }
        if (planes == null || query == null || hits == null || query.length < 8 || count < 0) {
            return -1;
        }
        double strideD = query[6];
        double capD = query[7];
        if (!Double.isFinite(strideD) || strideD != Math.rint(strideD)
                || strideD < count || strideD > Integer.MAX_VALUE) {
            return -1;
        }
        long stride = (long) strideD;
        if (stride * 6L > planes.length) {
            return -1;
        }
        if (!Double.isFinite(capD) || capD != Math.rint(capD)
                || capD < 0.0D || capD > Integer.MAX_VALUE) {
            return -1;
        }
        long cap = (long) capD;
        if (cap > hits.length) {
            return -1;
        }
        try {
            return RustJniNative.aabbFilter(planes, query, hits, count);
        } catch (Throwable t) {
            disable("native AABB filter failed; disabling native backend", t);
            return -1;
        }
    }

    public static synchronized void disable(String reason, Throwable error) {
        if (available || aabbAvailable || !attempted) {
            if (error == null) {
                Nephritis.LOGGER.warn("Native backend disabled: {}", reason);
            } else {
                Nephritis.LOGGER.warn("Native backend disabled: {}", reason, error);
            }
        }
        available = false;
        aabbAvailable = false;
        aabbKernel = "unavailable";
        soaAvailable = false;
    }

    private static void ensureInitialized() {
        if (initialized) return;
        synchronized (NativeBridge.class) {
            if (initialized) return;
            attempted = true;
            String requested = System.getProperty("nephritis.native.backend", "auto").toLowerCase(Locale.ROOT);
            if ("java".equals(requested) || "none".equals(requested) || "off".equals(requested)) {
                available = false;
                aabbAvailable = false;
                aabbKernel = "unavailable";
                Nephritis.LOGGER.debug("Nephritis native backend disabled via -Dnephritis.native.backend={}; using Java fallback.", requested);
                initialized = true;
                return;
            }
            if (!"auto".equals(requested) && !"jni".equals(requested) && !"native".equals(requested)) {
                Nephritis.LOGGER.warn("Unknown -Dnephritis.native.backend={} (use auto, jni or java); using auto.", requested);
            }

            try {
                Path nativePath = prepareNativeLibrary();
                RustJniNative.loadLibrary(nativePath.toAbsolutePath().toString());
                initializeSimd();
                smokeTest();
                initializeSoa();
                available = true;
                Nephritis.LOGGER.debug("Nephritis native backend: JNI + Rust ACTIVE");
            } catch (CorruptNativeException e) {
                available = false;
                aabbAvailable = false;
                aabbKernel = "unavailable";
                Nephritis.LOGGER.warn(
                    "Nephritis native library {} is corrupted: {}. Rebuild it with gradlew buildRustNative. Using Java fallback.",
                    e.resource, e.getMessage());
            } catch (Throwable t) {
                available = false;
                aabbAvailable = false;
                aabbKernel = "unavailable";
                Nephritis.LOGGER.warn("Nephritis native backend unavailable; using Java fallback.", t);
            } finally {
                initialized = true;
            }
        }
    }

    private static void initializeSimd() {
        try {
            String requested = System.getProperty("nephritis.simd.kernel", "auto").toLowerCase(Locale.ROOT);
            int level = -1;
            for (int i = 0; i < SIMD_LEVELS.length; i++) {
                if (SIMD_LEVELS[i].equals(requested)) level = i;
            }
            if (level < 0 && !requested.equals("auto")) {
                Nephritis.LOGGER.warn("Unknown -Dnephritis.simd.kernel={} (use auto, scalar, sse2, avx2 or avx512); using auto.", requested);
            }
            int active = RustJniNative.simdSelect(level);
            if (active < 0) {
                Nephritis.LOGGER.warn("SIMD kernel '{}' is not supported by this CPU; using the best supported one.", requested);
                active = RustJniNative.simdSelect(-1);
            }
            if (active < 0 || active >= SIMD_LEVELS.length) {
                throw new IllegalStateException("Rust returned an invalid SIMD level: " + active);
            }
            simdSmokeTest();
            aabbKernel = SIMD_LEVELS[active];
            aabbAvailable = true;
            Nephritis.LOGGER.debug("Nephritis SIMD AABB kernel: {} (cramming pair kernel uses the same level)", aabbKernel);
        } catch (Throwable t) {
            aabbAvailable = false;
            aabbKernel = "unavailable";
            Nephritis.LOGGER.warn("Nephritis SIMD AABB kernel unavailable; using the Java AABB path.", t);
        }
    }

    private static void initializeSoa() {
        try {
            int stride = 64;
            int tableSize = 256;
            int maxPlayers = 8;
            ByteBuffer hot = ByteBuffer.allocateDirect(((stride * 80) + 63) & ~63).order(ByteOrder.nativeOrder());
            ByteBuffer cold = ByteBuffer.allocateDirect(((stride * 29) + 63) & ~63).order(ByteOrder.nativeOrder());
            ByteBuffer grid = ByteBuffer.allocateDirect(64 + stride * 52 + tableSize * 4).order(ByteOrder.nativeOrder());
            ByteBuffer players = ByteBuffer.allocateDirect(((maxPlayers * 24) + 63) & ~63).order(ByteOrder.nativeOrder());
            ByteBuffer hits = ByteBuffer.allocateDirect(stride * 4).order(ByteOrder.nativeOrder());
            long addr = RustJniNative.directBufferAddress(hot);
            if (addr == 0L) {
                throw new IllegalStateException("directBufferAddress returned 0");
            }
            int rc = RustJniNative.soaTickBatch(
                hot, cold, grid, players,
                0, 0, stride, tableSize, maxPlayers,
                2.0f, 0.35f, 1024.0f, 0
            );
            if (rc != 0) {
                throw new IllegalStateException("soaTickBatch smoke test returned " + rc);
            }
            int q = RustJniNative.soaQueryAabb(grid, -1f, -1f, -1f, 1f, 1f, 1f, 0, 0, hits, stride);
            if (q != 0) {
                throw new IllegalStateException("soaQueryAabb smoke test returned " + q);
            }
            soaAvailable = true;
            Nephritis.LOGGER.debug("Nephritis Zero-Copy SoA native kernel: ACTIVE (DirectByteBuffer)");
        } catch (UnsatisfiedLinkError e) {
            soaAvailable = false;
            Nephritis.LOGGER.debug("Nephritis native binary lacks SoA exports; using Java SoA fallback.");
        } catch (Throwable t) {
            soaAvailable = false;
            Nephritis.LOGGER.warn("Nephritis Zero-Copy SoA native smoke test failed; using Java SoA fallback.", t);
        }
    }

    private static void simdSmokeTest() {
        double inf = Double.POSITIVE_INFINITY;
        double ninf = Double.NEGATIVE_INFINITY;
        int stride = 16;
        double[] planes = new double[6 * stride];
        double[][] boxes = {
            {0.0, 0.0, 0.0, 1.0, 1.0, 1.0},
            {10.0, 10.0, 10.0, 11.0, 11.0, 11.0},
            {1.0, 0.0, 0.0, 2.0, 1.0, 1.0},
            {0.5, 0.5, 0.5, 3.0, 3.0, 3.0},
            {inf, inf, inf, ninf, ninf, ninf},
            {Double.NaN, 0.0, 0.0, 1.0, 1.0, 1.0},
            {-5.0, -5.0, -5.0, 0.0, 0.0, 0.0},
            {-0.5, 0.25, 0.25, 0.5, 0.75, 0.75},
            {0.25, 0.25, 0.25, 0.75, 0.75, 0.75}
        };
        for (int slot = 0; slot < boxes.length; slot++) {
            for (int plane = 0; plane < 6; plane++) {
                planes[plane * stride + slot] = boxes[slot][plane];
            }
        }
        double[] query = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0, (double) stride, (double) stride};
        int[] hits = new int[stride];
        int found = RustJniNative.aabbFilter(planes, query, hits, boxes.length);
        if (found != 4 || hits[0] != 0 || hits[1] != 3 || hits[2] != 7 || hits[3] != 8) {
            throw new IllegalStateException("Rust AABB smoke-test returned an invalid result: " + found);
        }
    }

    private static void smokeTest() {
        double[] crammingRequest = {
            1.0D, 1.0D, 0.0D, 0.0D, 0.5D, 0.0D, 1.0D, 1.0D,
            2.0D, 1.0D, 0.1D, 0.0D, 0.5D, 0.0D, 1.0D, 2.0D
        };
        double[] crammingResult = new double[8];
        RustJniNative.computeCramming(crammingRequest, crammingResult, 2);
        for (double v : crammingResult) {
            if (!Double.isFinite(v)) {
                throw new IllegalStateException("Rust cramming smoke-test returned non-finite output");
            }
        }
        double expectedPdx = Math.sqrt(0.1D) * 0.05D;
        if (crammingResult[0] != 1.0D
            || crammingResult[4] != 2.0D
            || crammingResult[3] != 1.0D
            || crammingResult[7] != 1.0D
            || Math.abs(crammingResult[1] + expectedPdx) >= 1e-9D
            || Math.abs(crammingResult[5] - expectedPdx) >= 1e-9D
            || Math.abs(crammingResult[2]) >= 1e-12D
            || Math.abs(crammingResult[6]) >= 1e-12D) {
            throw new IllegalStateException("Rust cramming smoke-test returned an invalid result");
        }
    }

    private static Path prepareNativeLibrary() throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String resource;
        String prefix;
        String ext;
        boolean windows = os.contains("win");
        boolean macos = os.contains("mac") || os.contains("darwin");
        if (windows) {
            if (!(arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64"))) {
                throw new IOException("Unsupported Windows architecture for Nephritis native backend: " + arch);
            }
            resource = "/assets/nephritis/natives/windows/nephritis_native.dll";
            prefix = "nephritis_native";
            ext = ".dll";
        } else if (os.contains("linux")) {
            if (arch.contains("aarch64") || arch.contains("arm64")) {
                resource = "/assets/nephritis/natives/linux-aarch64/libnephritis_native.so";
            } else if (arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64")) {
                resource = "/assets/nephritis/natives/linux/libnephritis_native.so";
            } else {
                throw new IOException("Unsupported Linux architecture for Nephritis native backend: " + arch);
            }
            prefix = "libnephritis_native";
            ext = ".so";
        } else if (macos) {
            if (arch.contains("aarch64") || arch.contains("arm64")) {
                resource = "/assets/nephritis/natives/macos-aarch64/libnephritis_native.dylib";
            } else if (arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64")) {
                resource = "/assets/nephritis/natives/macos/libnephritis_native.dylib";
            } else {
                throw new IOException("Unsupported macOS architecture for Nephritis native backend: " + arch);
            }
            prefix = "libnephritis_native";
            ext = ".dylib";
        } else {
            throw new IOException("Unsupported OS for Nephritis native backend: " + os);
        }

        Path dir = Path.of(System.getProperty("java.io.tmpdir"), "nephritis-native", "v1");
        Files.createDirectories(dir);

        byte[] bytes;
        String hash;
        try (InputStream in = RustJniNative.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Native resource not found: " + resource);
            }
            bytes = in.readAllBytes();
            hash = sha256(bytes);
            nativeResource = resource;
            nativeSha256 = hash;
            String problem = headerProblem(windows, macos, bytes);
            if (problem != null) {
                throw new CorruptNativeException(resource, problem);
            }
        }

        String shortHash = hash.substring(0, 12);
        Path target = dir.resolve(prefix + "-" + shortHash + ext);
        if (isMatchingFile(target, bytes.length, hash)) {
            return target;
        }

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
            if (isMatchingFile(target, bytes.length, hash)) {
                return target;
            }
            Path fallback = Files.createTempFile(dir, prefix + "-" + shortHash + "-", ext);
            Files.write(fallback, bytes);
            fallback.toFile().deleteOnExit();
            return fallback;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static boolean isMatchingFile(Path path, int expectedLength, String expectedHash) throws IOException {
        return Files.isRegularFile(path)
            && Files.size(path) == expectedLength
            && expectedHash.equalsIgnoreCase(sha256(Files.readAllBytes(path)));
    }

    private static String headerProblem(boolean windows, boolean macos, byte[] bytes) {
        if (windows) {
            if (bytes.length < 0x40 || bytes[0] != 'M' || bytes[1] != 'Z') {
                return "missing MZ header";
            }
            ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            int peOffset = buffer.getInt(0x3C);
            if (peOffset < 0x40 || peOffset > bytes.length - 6) {
                return "invalid e_lfanew " + peOffset;
            }
            if (bytes[peOffset] != 'P' || bytes[peOffset + 1] != 'E'
                || bytes[peOffset + 2] != 0 || bytes[peOffset + 3] != 0) {
                return "missing PE signature at offset " + peOffset;
            }
            int machine = buffer.getShort(peOffset + 4) & 0xFFFF;
            if (machine != 0x8664) {
                return "machine is 0x" + Integer.toHexString(machine) + ", expected 0x8664";
            }
            return null;
        }
        if (macos) {
            if (bytes.length < 4) return "missing Mach-O header";
            int magic = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt();
            if (magic != 0xFEEDFACF && magic != 0xCFFAEDFE && magic != 0xCAFEBABE && magic != 0xBEBAFECA) {
                return "invalid Mach-O magic 0x" + Integer.toHexString(magic);
            }
            return null;
        }
        if (bytes.length < 20 || bytes[0] != 0x7F || bytes[1] != 'E' || bytes[2] != 'L' || bytes[3] != 'F') {
            return "missing ELF header";
        }
        return null;
    }

    private static final class CorruptNativeException extends IOException {
        private final String resource;

        private CorruptNativeException(String resource, String problem) {
            super(problem);
            this.resource = resource;
        }
    }

    private static String sha256(byte[] bytes) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder result = new StringBuilder(hash.length * 2);
            for (byte value : hash) result.append(String.format("%02x", value));
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable in this JVM", e);
        }
    }
}
