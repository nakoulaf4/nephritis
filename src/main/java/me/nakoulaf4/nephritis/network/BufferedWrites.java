package me.nakoulaf4.nephritis.network;

import io.netty.channel.EventLoop;
import io.netty.util.concurrent.SingleThreadEventExecutor;

/**
 * When a server listener brackets writes with suspendFlushing / resumeFlushing
 * (including tick-phase holds), queue non-terminal buffered writes into Netty's
 * ordinary MPSC task queue via lazyExecute without waking the selector on every
 * packet. There is no secondary queue and normal flushes always wake via execute().
 */
public final class BufferedWrites {
    public interface Owner {
        void nephritis$install(BufferedWrites writes);
        void nephritis$buffering(boolean active);
        boolean nephritis$consumeDirty();
    }

    private final SingleThreadEventExecutor executor;
    private volatile Thread producer;
    private boolean dirty;

    BufferedWrites(SingleThreadEventExecutor executor) {
        this.executor = executor;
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
        producer = active ? Thread.currentThread() : null;
        if (active) dirty = false;
    }

    public boolean consumeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    public boolean submit(EventLoop loop, Runnable task) {
        if (executor != loop || producer != Thread.currentThread()) return false;
        dirty = true;
        executor.lazyExecute(task);
        NetworkMetrics.recordDeferredWakeup();
        return true;
    }
}
