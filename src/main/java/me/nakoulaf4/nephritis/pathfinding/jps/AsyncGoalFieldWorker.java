package me.nakoulaf4.nephritis.pathfinding.jps;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public final class AsyncGoalFieldWorker {
    private static final int QUEUE_CAPACITY = 64;
    private static final int MAX_WORKERS = 2;
    private static final int MAX_RECYCLED_FIELDS = 64;

    private static final ConcurrentLinkedQueue<GoalField> RECYCLE_POOL = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger RECYCLED_COUNT = new AtomicInteger();

    public static final class Outcome {
        public final long epoch;
        public final long restartEpoch;
        public final Object sectionStamp;
        public final long targetKey;
        public final long rulesKey;
        public final boolean partial;
        public final GoalField field;
        public final boolean fallbackNeeded;
        public final Throwable error;

        private Outcome(long epoch, long restartEpoch, Object sectionStamp, long targetKey, long rulesKey, boolean partial,
                        GoalField field, boolean fallbackNeeded, Throwable error) {
            this.epoch = epoch;
            this.restartEpoch = restartEpoch;
            this.sectionStamp = sectionStamp;
            this.targetKey = targetKey;
            this.rulesKey = rulesKey;
            this.partial = partial;
            this.field = field;
            this.fallbackNeeded = fallbackNeeded;
            this.error = error;
        }

        static Outcome success(long epoch, long restartEpoch, Object sectionStamp, long targetKey, long rulesKey, boolean partial, GoalField field) {
            return new Outcome(epoch, restartEpoch, sectionStamp, targetKey, rulesKey, partial, field, false, null);
        }

        static Outcome fallback(long epoch, long restartEpoch, Object sectionStamp, long targetKey, long rulesKey, boolean partial, Throwable error) {
            return new Outcome(epoch, restartEpoch, sectionStamp, targetKey, rulesKey, partial, null, true, error);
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
            int threads = Math.min(MAX_WORKERS, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
            ThreadFactory factory = r -> {
                Thread t = new Thread(r, "Nephritis-PathWorker-" + THREAD_ID.getAndIncrement());
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY);
                return t;
            };
            p = new ThreadPoolExecutor(
                threads,
                threads,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                factory,
                new ThreadPoolExecutor.AbortPolicy()
            );
            executor = p;
            return p;
        }
    }

    public static void prewarm() {
        pool().prestartCoreThread();
    }

    private static GoalField acquireField() {
        GoalField f = RECYCLE_POOL.poll();
        if (f != null) {
            RECYCLED_COUNT.decrementAndGet();
            return f;
        }
        return new GoalField();
    }

    public static void recycle(GoalField field) {
        if (field == null) return;
        if (RECYCLED_COUNT.get() >= MAX_RECYCLED_FIELDS) return;
        field.invalidate();
        if (RECYCLED_COUNT.incrementAndGet() <= MAX_RECYCLED_FIELDS) {
            RECYCLE_POOL.offer(field);
        } else {
            RECYCLED_COUNT.decrementAndGet();
        }
    }

    public static boolean submit(
        CellCache snapshot,
        long epoch,
        long restartEpoch,
        Object sectionStamp,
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
            GoalField field = acquireField();
            boolean handedOff = false;
            try {
                field.epoch = epoch;
                field.restartEpoch = restartEpoch;
                field.sectionStamp = sectionStamp;
                field.targetKey = targetKey;
                field.rulesKey = rulesKey;
                if (partial) {
                    field.buildPartial(snapshot, gx, gy, gz, bx, by, bz, cfg, radius, maxNodes);
                } else {
                    field.build(snapshot, gx, gy, gz, cfg, radius, maxNodes);
                }
                handedOff = true;
                onComplete.accept(Outcome.success(epoch, restartEpoch, sectionStamp, targetKey, rulesKey, partial, field));
            } catch (CellCache.SnapshotMiss miss) {
                onComplete.accept(Outcome.fallback(epoch, restartEpoch, sectionStamp, targetKey, rulesKey, partial, null));
            } catch (Throwable t) {
                onComplete.accept(Outcome.fallback(epoch, restartEpoch, sectionStamp, targetKey, rulesKey, partial, t));
            } finally {
                if (!handedOff) recycle(field);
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
            RECYCLE_POOL.clear();
            RECYCLED_COUNT.set(0);
        }
    }
}
