package lab;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.util.Arrays;

/** One server thread owns all counters. All durations are inclusive, in nanoseconds. */
public final class Phases {
    private static final long[] starts = new long[14];
    private static final long[] totals = new long[14];
    private static PrintWriter out;
    private static Thread server;
    private static int tick, buffered, immediate, wake, selector;

    public static void begin(int phase) {
        if (phase == 0) {
            if (out == null) {
                try {
                    out = new PrintWriter("phases.csv");
                    out.println("tick,total,level,tracker,chunks,connections,chunk_sender,buffered,"
                        + "immediate,wake,selector,size,extract,construct,light,select,packed");
                    Runtime.getRuntime().addShutdownHook(new Thread(out::close));
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }
            server = Thread.currentThread();
            Arrays.fill(totals, 0);
            buffered = immediate = wake = selector = 0;
        }
        if (Thread.currentThread() == server) starts[phase] = System.nanoTime();
    }

    public static void end(int phase) {
        if (Thread.currentThread() != server) return;
        totals[phase] += System.nanoTime() - starts[phase];
        if (phase == 0) {
            server = null;
            out.println(tick + "," + totals[0] + "," + totals[1] + "," + totals[2] + "," + totals[3]
                + "," + totals[4] + "," + totals[5] + "," + buffered + "," + immediate + "," + wake + "," + selector
                + "," + totals[8] + "," + totals[9] + "," + totals[10] + "," + totals[11]
                + "," + totals[12] + "," + totals[13]);
            if (++tick % 20 == 0) out.flush();
        }
    }

    public static void packed(boolean success) {
        if (success && Thread.currentThread() == server) totals[13]++;
    }

    public static void send(boolean flush) {
        if (Thread.currentThread() != server) return;
        if (flush) immediate++;
        else buffered++;
    }

    public static void wake() {
        if (Thread.currentThread() == server) wake++;
    }

    public static void selector() {
        if (Thread.currentThread() == server) selector++;
    }
}
