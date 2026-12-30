package me.nakoulaf4.nephritis.network;

import io.netty.channel.EventLoop;
import io.netty.util.concurrent.SingleThreadEventExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * When a server listener brackets writes with suspendFlushing / resumeFlushing
 * (including tick-phase holds), either queues via lazyExecute or batches up to
 * BATCH_CAP write tasks per connection into a single EventLoop.execute() submission
 * while preserving strict FIFO ordering before any flushed/terminal write.
 */
public final class BufferedWrites {
    private static final Logger LOGGER = LoggerFactory.getLogger("NephritisNetwork");
    static final int BATCH_CAP = 512;

    public interface Owner {
        void nephritis$install(BufferedWrites writes);
        void nephritis$buffering(boolean active);
        boolean nephritis$consumeDirty();
    }

    private final SingleThreadEventExecutor executor;
    private final boolean batching;
    private final boolean lazyWake;
    private volatile Thread producer;
    private boolean dirty;
    private Runnable[] pending;
    private int pendingCount;

    BufferedWrites(SingleThreadEventExecutor executor) {
        this(executor, false, true);
    }

    private BufferedWrites(SingleThreadEventExecutor executor, boolean batching, boolean lazyWake) {
        this.executor = executor;
        this.batching = batching;
        this.lazyWake = lazyWake;
    }

    public static BufferedWrites batched(SingleThreadEventExecutor executor, boolean lazyWake) {
        return new BufferedWrites(executor, true, lazyWake);
    }

    // A custom event loop may instrument execute() or impose additional ordering rules.
    // Do not link optional Linux or macOS transport classes on other platforms.
    static boolean supported(SingleThreadEventExecutor executor) {
        return switch (executor.getClass().getName()) {
            case "io.netty.channel.nio.NioEventLoop", "io.netty.channel.epoll.EpollEventLoop",
                 "io.netty.channel.kqueue.KQueueEventLoop", "io.netty.channel.SingleThreadIoEventLoop" -> true;
            default -> false;
        };
    }

    public void buffering(boolean active) {
        if (active) {
            if (pendingCount > 0 && producer == Thread.currentThread()) {
                drainBatch(false);
            }
            producer = Thread.currentThread();
            dirty = false;
        } else {
            if (pendingCount > 0 && producer == Thread.currentThread()) {
                drainBatch(false);
            }
            producer = null;
        }
    }

    public void flushPending() {
        if (pendingCount > 0 && producer == Thread.currentThread()) {
            drainBatch(false);
        }
    }

    public boolean consumeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    public boolean submit(EventLoop loop, Runnable task) {
        if (executor != loop || producer != Thread.currentThread()) return false;
        dirty = true;
        if (!batching) {
            executor.lazyExecute(task);
            NetworkMetrics.recordDeferredWakeup();
            return true;
        }
        Runnable[] buf = pending;
        int n = pendingCount;
        if (buf == null) {
            buf = new Runnable[32];
            pending = buf;
        } else if (n == buf.length) {
            buf = Arrays.copyOf(buf, Math.min(BATCH_CAP, n << 1));
            pending = buf;
        }
        buf[n++] = task;
        pendingCount = n;
        if (n >= BATCH_CAP) {
            drainBatch(true);
        }
        NetworkMetrics.recordDeferredWakeup();
        return true;
    }

    private void drainBatch(boolean preferLazy) {
        int n = pendingCount;
        if (n == 0) return;
        Runnable[] batch = pending;
        pending = null;
        pendingCount = 0;
        Runnable runner = (n == 1) ? batch[0] : new BatchTask(batch, n);
        if (preferLazy && lazyWake) {
            executor.lazyExecute(runner);
        } else {
            executor.execute(runner);
        }
    }

    private static final class BatchTask implements Runnable {
        private final Runnable[] tasks;
        private final int count;

        BatchTask(Runnable[] tasks, int count) {
            this.tasks = tasks;
            this.count = count;
        }

        @Override
        public void run() {
            for (int i = 0; i < count; i++) {
                try {
                    tasks[i].run();
                } catch (Throwable t) {
                    LOGGER.warn("Buffered packet write task failed", t);
                }
            }
        }
    }
}
