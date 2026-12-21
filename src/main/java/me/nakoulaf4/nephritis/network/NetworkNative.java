package me.nakoulaf4.nephritis.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Array;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Stable Panama ABI (JDK 22+). Resolve the types once at bootstrap so the same
 * mod class files verify on the original Java 17 and 21 launchers.
 */
public final class NetworkNative {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisNetwork");
    static final int ZLIB = 1, ZSTD = 2, LZ4 = 3, UNZSTD = 4, UNLZ4 = 5;
    static final int ENCRYPT = 6, DECRYPT = 7, ENTITY_ZSTD = 8, ENTITY_LZ4 = 9;
    static final int CLASSIFIED_ZSTD = 10, CLASSIFIED_LZ4 = 11;
    static final int CHUNK_ZLIB = 12, CHUNK_ZSTD = 13, CHUNK_LZ4 = 14;
    private static final ByteBuffer EMPTY = ByteBuffer.allocateDirect(0);
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    private static final MethodHandle CALL = load();

    private NetworkNative() {}

    public static boolean available() {
        return CALL != null;
    }

    static int invoke(int op, ByteBuffer input, ByteBuffer output, ByteBuffer extra) {
        if (extra == null) extra = EMPTY;
        if (CALL == null || !input.isDirect() || !output.isDirect() || output.isReadOnly()
            || !extra.isDirect() || extra.isReadOnly()) return -1;
        try {
            return (int) CALL.invokeExact(op, input, input.remaining(), output, output.remaining(), extra, extra.remaining());
        } catch (Throwable ex) {
            if (ex instanceof Error error && !(error instanceof LinkageError)) throw error;
            // Outbound callers have not consumed input or committed stream state yet.
            // A received negotiated frame cannot safely be reinterpreted as zlib.
            if (WARNED.compareAndSet(false, true)) LOG.warn("Network FFM call failed", ex);
            return -1;
        }
    }

    private static MethodHandle load() {
        if (Runtime.version().feature() < 22) return null;
        try {
            String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
            String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
            String stem = os.startsWith("windows") ? "windows" : os.startsWith("linux") ? "linux"
                : os.startsWith("mac") ? "macos" : null;
            if (stem == null) return null;
            if (arch.equals("aarch64") || arch.equals("arm64")) stem += "-aarch64";
            else if (!arch.equals("amd64") && !arch.equals("x86_64")) return null;
            String name = System.mapLibraryName("nephritis_net");
            String resource = "/assets/nephritis/natives/" + stem + "/" + name;
            Path path;
            try (var in = NetworkNative.class.getResourceAsStream(resource)) {
                if (in == null) {
                    LOG.info("No bundled {} for {}, using vanilla network codecs", name, stem);
                    return null;
                }
                Path dir = Files.createTempDirectory("nephritis-net-");
                dir.toFile().deleteOnExit();
                path = dir.resolve(name);
                Files.copy(in, path, StandardCopyOption.REPLACE_EXISTING);
                path.toFile().deleteOnExit();
            }
            MethodHandle handle = bind(path);
            int version = (int) handle.invokeExact(0, EMPTY, 0, EMPTY, 0, EMPTY, 0);
            if (version != 0x4e500001) throw new IllegalStateException("Unexpected network ABI");
            LOG.info("Nephritis network FFM ready ({})", stem);
            return handle;
        } catch (Throwable ex) {
            if (ex instanceof VirtualMachineError error) throw error;
            LOG.warn("Network FFM unavailable, keeping vanilla codecs: {}", ex.toString());
            return null;
        }
    }

    private static MethodHandle bind(Path path) throws ReflectiveOperationException {
        Class<?> arena = Class.forName("java.lang.foreign.Arena");
        Class<?> lookup = Class.forName("java.lang.foreign.SymbolLookup");
        Class<?> linker = Class.forName("java.lang.foreign.Linker");
        Class<?> segment = Class.forName("java.lang.foreign.MemorySegment");
        Class<?> layout = Class.forName("java.lang.foreign.MemoryLayout");
        Class<?> values = Class.forName("java.lang.foreign.ValueLayout");
        Class<?> descriptor = Class.forName("java.lang.foreign.FunctionDescriptor");
        Object options = Array.newInstance(Class.forName("java.lang.foreign.Linker$Option"), 0);
        // Windows locks a loaded DLL. Release the shared scope before the VM's
        // delete-on-exit pass. Arena.close also protects any in-flight downcall.
        var scope = (AutoCloseable) arena.getMethod("ofShared").invoke(null);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                scope.close();
            } catch (Exception busy) {
                // A still active connection can be finishing a write during shutdown.
                LOG.debug("Network library still in use at shutdown", busy);
            }
        }, "Nephritis network shutdown"));
        Object library = lookup.getMethod("libraryLookup", Path.class, arena).invoke(null, path, scope);
        Object function = ((Optional<?>) lookup.getMethod("find", String.class)
            .invoke(library, "nephritis_net_v1")).orElseThrow();
        Object integer = values.getField("JAVA_INT").get(null);
        Object pointer = values.getField("ADDRESS").get(null);
        Object args = Array.newInstance(layout, 7);
        for (int i = 0; i < 7; i++) Array.set(args, i, i % 2 == 0 ? integer : pointer);
        Object type = descriptor.getMethod("of", layout, args.getClass()).invoke(null, integer, args);
        Object abi = linker.getMethod("nativeLinker").invoke(null);
        MethodHandle call = (MethodHandle) linker.getMethod("downcallHandle", segment, descriptor, options.getClass())
            .invoke(abi, function, type, options);
        MethodHandle ofBuffer = MethodHandles.publicLookup()
            .findStatic(segment, "ofBuffer", MethodType.methodType(segment, Buffer.class))
            .asType(MethodType.methodType(segment, ByteBuffer.class));
        for (int i = 1; i < 7; i += 2) call = MethodHandles.filterArguments(call, i, ofBuffer);
        return call;
    }
}
