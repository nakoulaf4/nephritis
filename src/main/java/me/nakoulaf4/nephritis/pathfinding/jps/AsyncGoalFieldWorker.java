package me.nakoulaf4.nephritis.pathfinding.jps;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public final class AsyncGoalFieldWorker {
    private static final int QUEUE_CAPACITY = 8;
    private static final int MAX_WORKERS = 2;

    public static final class Outcome {
        public final long epoch;
        public final long targetKey;
        public final long rulesKey;
        public final boolean partial;
        public final GoalField field;
        public final boolean fallbackNeeded;
        public final Throwable error;

        private Outcome(long epoch, long targetKey, long rulesKey, boolean partial,
                        GoalField field, boolean fallbackNeeded, Throwable error) {
            this.epoch = epoch;
            this.targetKey = targetKey;
            this.rulesKey = rulesKey;
            this.partial = partial;
            this.field = field;
            this.fallbackNeeded = fallbackNeeded;
            this.error = error;
        }

        static Outcome success(long epoch, long targetKey, long rulesKey, boolean partial, GoalField field) {
            return new Outcome(epoch, targetKey, rulesKey, partial, field, false, null);
        }

        static Outcome fallback(long epoch, long targetKey, long rulesKey, boolean partial, Throwable error) {
            return new Outcome(epoch, targetKey, rulesKey, partial, null, true, error);
        }
    }

    private static volatile ThreadPoolExecutor executor;
    private static final AtomicInteger THREAD_ID = new AtomicInteger(1);

    private AsyncGoalFieldWorker() {}

    private static ThreadPoolExecutor pool() {
        ThreadPoolExecutor p = executor;
        if (p != null && !p.isShutdown()) return p;
        synchronized (AsyncGoalFieldWorker.class) {
            p = executor;
            if (p != null && !p.isShutdown()) return p;
            int threads = Math.min(MAX_WORKERS, Math.max(1, Runtime.getRuntime().availableProcessors() / 4));
            ThreadFactory factory = r -> {
                Thread t = new Thread(r, "Nephritis-PathWorker-" + THREAD_ID.getAndIncrement());
                t.setDaemon(true);
                t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
                return t;
            };
            p = new ThreadPoolExecutor(
                threads,
                threads,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                factory,
                new ThreadPoolExecutor.AbortPolicy()
            );
            p.allowCoreThreadTimeOut(true);
            executor = p;
            return p;
        }
    }

    public static boolean submit(
        CellCache snapshot,
        long epoch,
        long targetKey,
        long rulesKey,
        int gx,
        int gy,
        int gz,
        boolean partial,
        int bx,
        int by,
        int bz,
        Config cfgTemplate,
        int radius,
        int maxNodes,
        Consumer<Outcome> onComplete
    ) {
        Config cfg = new Config();
        cfg.reach = cfgTemplate.reach;
        cfg.maxStepUp = cfgTemplate.maxStepUp;
        cfg.jump16 = cfgTemplate.jump16;
        cfg.maxFall = cfgTemplate.maxFall;
        cfg.maxRange = cfgTemplate.maxRange;
        cfg.maxNodes = cfgTemplate.maxNodes;
        cfg.hWeight = cfgTemplate.hWeight;

        Runnable task = () -> {
            try {
                GoalField field = new GoalField();
                field.epoch = epoch;
                field.targetKey = targetKey;
                field.rulesKey = rulesKey;
                if (partial) {
                    field.buildPartial(snapshot, gx, gy, gz, bx, by, bz, cfg, radius, maxNodes);
                } else {
                    field.build(snapshot, gx, gy, gz, cfg, radius, maxNodes);
                }
                onComplete.accept(Outcome.success(epoch, targetKey, rulesKey, partial, field));
            } catch (CellCache.SnapshotMiss miss) {
                onComplete.accept(Outcome.fallback(epoch, targetKey, rulesKey, partial, null));
            } catch (Throwable t) {
                onComplete.accept(Outcome.fallback(epoch, targetKey, rulesKey, partial, t));
            }
        };

        try {
            pool().execute(task);
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    public static void shutdown() {
        synchronized (AsyncGoalFieldWorker.class) {
            ThreadPoolExecutor p = executor;
            executor = null;
            if (p != null) {
                p.shutdownNow();
            }
        }
    }
}
