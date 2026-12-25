package me.nakoulaf4.nephritis.network;

import io.netty.channel.EventLoop;
import io.netty.channel.EventLoopGroup;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.EventExecutorChooserFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Clean-room adaptive Netty event-loop sizing and least-loaded player assignment.
 * In auto mode, leaves Windows and high-core hosts on vanilla thread counts and
 * only expands dedicated low-core non-Windows servers up to min(maxPlayers, 64).
 */
public final class NetworkEventLoops {
    private static final Logger LOG = LoggerFactory.getLogger("NephritisNetwork");
    private static final int MAX_THREADS = 64;
    private static volatile LeastLoadedChooser activeChooser;
    private static volatile int activeThreads;
    private static volatile String activeMode = "vanilla";

    private NetworkEventLoops() {}

    public static int resolveThreadCount(int configuredThreads, int maxPlayers, boolean dedicated) {
        if (configuredThreads > 0) return Math.min(configuredThreads, MAX_THREADS);
        if (configuredThreads == 0) return 0; // explicitly vanilla
        if (configuredThreads == -2) {
            // Forced per-player mode (even on Windows, e.g. for benchmarking or explicit override)
            if (System.getProperty("io.netty.eventLoopThreads") != null) return 0;
            return Math.max(1, Math.min(Math.max(maxPlayers, 2), MAX_THREADS));
        }
        // Auto mode (-1)
        if (!dedicated || System.getProperty("io.netty.eventLoopThreads") != null) return 0;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("win")) return 0;
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        if (maxPlayers <= cores * 2) return 0;
        return Math.min(maxPlayers, MAX_THREADS);
    }

    public static EventExecutorChooserFactory chooserFactory() {
        return executors -> {
            LeastLoadedChooser chooser = new LeastLoadedChooser(executors);
            activeChooser = chooser;
            return chooser;
        };
    }

    public static void recordActive(int threads, String mode) {
        activeThreads = threads;
        activeMode = mode;
        LOG.debug("Nephritis adaptive Netty event loop group active ({}, threads={})", mode, threads);
    }

    public static String activeSummary() {
        return activeThreads > 0 ? activeMode + "(" + activeThreads + ")" : activeMode;
    }

    public static void onChannelActive(EventLoop loop) {
        LeastLoadedChooser chooser = activeChooser;
        if (chooser != null && loop != null) chooser.adjust(loop, 1);
    }

    public static void onChannelInactive(EventLoop loop) {
        LeastLoadedChooser chooser = activeChooser;
        if (chooser != null && loop != null) chooser.adjust(loop, -1);
    }

    //? if >=1.21.11 {
    /*public static EventLoopGroup createGroup(int threads, ThreadFactory factory,
                                             io.netty.channel.IoHandlerFactory ioHandler, String label) {
        recordActive(threads, label);
        return new io.netty.channel.MultiThreadIoEventLoopGroup(
            threads, new io.netty.util.concurrent.ThreadPerTaskExecutor(factory), chooserFactory(), ioHandler);
    }
    *///? } else {
    public static EventLoopGroup createNioGroup(int threads, ThreadFactory factory) {
        recordActive(threads, "NIO");
        return new io.netty.channel.nio.NioEventLoopGroup(
            threads, new io.netty.util.concurrent.ThreadPerTaskExecutor(factory), chooserFactory(),
            java.nio.channels.spi.SelectorProvider.provider(),
            io.netty.channel.DefaultSelectStrategyFactory.INSTANCE,
            io.netty.util.concurrent.RejectedExecutionHandlers.reject());
    }

    public static EventLoopGroup createEpollGroup(int threads, ThreadFactory factory) {
        recordActive(threads, "Epoll");
        return new io.netty.channel.epoll.EpollEventLoopGroup(
            threads, new io.netty.util.concurrent.ThreadPerTaskExecutor(factory), chooserFactory(),
            io.netty.channel.DefaultSelectStrategyFactory.INSTANCE,
            io.netty.util.concurrent.RejectedExecutionHandlers.reject());
    }
    //? }

    static final class LeastLoadedChooser implements EventExecutorChooserFactory.EventExecutorChooser {
        private final EventExecutor[] executors;
        private final AtomicInteger[] loads;
        private final Map<EventExecutor, AtomicInteger> byExecutor;
        private final AtomicInteger cursor = new AtomicInteger();

        LeastLoadedChooser(EventExecutor[] executors) {
            this.executors = executors.clone();
            this.loads = new AtomicInteger[executors.length];
            IdentityHashMap<EventExecutor, AtomicInteger> map = new IdentityHashMap<>(executors.length * 2);
            for (int i = 0; i < executors.length; i++) {
                AtomicInteger counter = new AtomicInteger();
                loads[i] = counter;
                map.put(executors[i], counter);
            }
            this.byExecutor = map;
        }

        @Override
        public EventExecutor next() {
            int n = executors.length;
            if (n == 1) return executors[0];
            int start = Integer.remainderUnsigned(cursor.getAndIncrement(), n);
            int bestIndex = start;
            int bestLoad = loads[start].get();
            if (bestLoad == 0) return executors[start];
            for (int offset = 1; offset < n; offset++) {
                int idx = (start + offset) % n;
                int load = loads[idx].get();
                if (load < bestLoad) {
                    bestLoad = load;
                    bestIndex = idx;
                    if (load == 0) break;
                }
            }
            return executors[bestIndex];
        }

        void adjust(EventExecutor loop, int delta) {
            AtomicInteger counter = byExecutor.get(loop);
            if (counter != null) {
                counter.updateAndGet(v -> Math.max(0, v + delta));
            }
        }
    }
}
