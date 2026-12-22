package lab;

import com.sun.management.OperatingSystemMXBean;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.util.concurrent.atomic.LongAdder;

public final class TickCounters {
    private static final OperatingSystemMXBean OS = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
    private static final ThreadMXBean THREADS = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final LongAdder FLUSHES = new LongAdder();
    private static final PrintWriter OUT = open();
    private static long start;
    private static int ticks;

    private static PrintWriter open() {
        try {
            PrintWriter out = new PrintWriter("ticks.csv");
            out.println("epoch_ms,tick_ns,cpu_ns,allocated_bytes,flush_calls");
            Runtime.getRuntime().addShutdownHook(new Thread(out::close));
            return out;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public static void begin() {
        start = System.nanoTime();
    }

    public static void flush() {
        FLUSHES.increment();
    }

    public static void end() {
        long elapsed = System.nanoTime() - start;
        OUT.println(System.currentTimeMillis() + "," + elapsed + "," + OS.getProcessCpuTime()
            + "," + THREADS.getTotalThreadAllocatedBytes() + "," + FLUSHES.sum());
        if (++ticks % 20 == 0) OUT.flush();
    }
}
