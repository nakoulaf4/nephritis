package me.nakoulaf4.nephritis.network;

import io.netty.channel.EventLoop;
import io.netty.util.concurrent.SingleThreadEventExecutor;

/**
 * A server listener already brackets player writes with suspendFlushing and resumeFlushing.
 * Use Netty's ordinary task queue without waking its selector on every buffered movement.
 * There is no secondary queue and a normal flush always goes through the original executor.
 */
public final class BufferedWrites {
    public interface Owner {
        void nephritis$install(BufferedWrites writes);
        void nephritis$buffering(boolean active);
    }

    private final SingleThreadEventExecutor executor;
    private volatile Thread producer;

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
    }

    public boolean submit(EventLoop loop, Runnable task) {
        if (executor != loop || producer != Thread.currentThread()) return false;
        executor.lazyExecute(task);
        return true;
    }
}
