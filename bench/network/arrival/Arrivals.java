package lab;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;

/** Test agent only. No network listeners. Only the server thread writes to the event arrays. */
public final class Arrivals {
    private static final int LIMIT = 400_000;
    private static final long[] TIMES = new long[LIMIT];
    private static final int[] IDS = new int[LIMIT];
    private static final byte[] YAWS = new byte[LIMIT];
    private static final String LABEL = System.getProperty("netbench.arrival");
    private static int used;

    private Arrivals() {}

    public static void start() throws Exception {
        if (LABEL == null || !LABEL.matches("r[0-9]+(_try[2-7])?")) throw new IOException("Missing run label");
        align("before");
        Runtime.getRuntime().addShutdownHook(new Thread(Arrivals::save, "Arrival log"));
    }

    public static void capture(int id, byte yaw) {
        if (!Thread.currentThread().getName().equals("Server thread")) return;
        int cursor = used++;
        if (cursor >= LIMIT) return;
        TIMES[cursor] = System.nanoTime();
        IDS[cursor] = id;
        YAWS[cursor] = yaw;
    }

    // One local file round trip brackets a Java timestamp between two Python timestamps.
    // Repeat both before startup and at shutdown. No calibration I/O during the measurement.
    private static void align(String phase) throws Exception {
        Path request = Path.of(LABEL + "-" + phase + ".ping");
        Path response = Path.of(LABEL + "-" + phase + ".pong");
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!Files.exists(request)) {
            if (System.nanoTime() - limit > 0) throw new IOException("Missing calibration request");
            Thread.sleep(1);
        }
        try (var in = Files.newInputStream(request);
             var out = new DataOutputStream(Files.newOutputStream(response, StandardOpenOption.CREATE_NEW))) {
            for (int i = 0; i < 64; ++i) {
                int value;
                while ((value = in.read()) < 0) {
                    if (System.nanoTime() - limit > 0) throw new IOException("Clock calibration timeout");
                    Thread.onSpinWait();
                }
                if (value != i) throw new IOException("Unexpected clock sequence");
                out.writeLong(System.nanoTime());
                out.flush();
            }
        }
    }

    private static void save() {
        try {
            align("after");
            if (used < 1 || used > LIMIT) throw new IOException("Missing or truncated movement events");
            Path path = Path.of(LABEL + "-movement.bin");
            try (var out = new DataOutputStream(new BufferedOutputStream(
                    Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)))) {
                for (int i = 0; i < used; i++) {
                    out.writeInt(IDS[i]);
                    out.writeByte(YAWS[i]);
                    out.writeLong(TIMES[i]);
                }
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
