package me.nakoulaf4.nephritis.pathfinding;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.monitor.NephritisProfiler;
import me.nakoulaf4.nephritis.pathfinding.jps.AsyncGoalFieldWorker;
import me.nakoulaf4.nephritis.pathfinding.jps.CellCache;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import me.nakoulaf4.nephritis.pathfinding.jps.Config;
import me.nakoulaf4.nephritis.pathfinding.jps.GoalField;
import me.nakoulaf4.nephritis.pathfinding.jps.Pos;
import me.nakoulaf4.nephritis.pathfinding.jps.SharedSearch;
import me.nakoulaf4.nephritis.pathfinding.jps.WJps;
import me.nakoulaf4.nephritis.world.SectionVersionStamp;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21.1 {
/*import net.minecraft.world.level.pathfinder.PathType;
*///? } else {
import net.minecraft.world.level.pathfinder.BlockPathTypes;
//? }
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class JpsPathEngine {
    private static final String PROPERTY = "nephritis.pathfinding";
    private static final double DEFAULT_WEIGHT = 1.5;
    private static final double MIN_WEIGHT = 1.0;
    private static final double MAX_WEIGHT = 3.0;
    private static final int MAX_ERRORS = 3;
    private static final int MAX_LOGGED_MISMATCHES = 8;

    private static final int MAX_SHARED = 32;

    private static final int MAX_SHARED_BLOCKS = 16384;

    private static final int MEMO_BUCKETS = 8192;
    private static final int MEMO_MASK = MEMO_BUCKETS - 1;
    private static final int MEMO_SLOTS = MEMO_BUCKETS * 2;

    private static final int DEFAULT_GOAL_FIELD_SLOTS = 512;
    private static final int MIN_GOAL_FIELD_SLOTS = 1;
    private static final int MAX_GOAL_FIELD_SLOTS = 1024;
    private static final int HOT_TRACKER_SLOTS = 1024;
    private static final int ASYNC_TRACK_SLOTS = 128;
    private static final int GOAL_FIELD_PROMOTE_HITS = 2;
    private static final int GOAL_FIELD_MIN_BUDGET = 64;
    private static final int GOAL_FIELD_MIN_RADIUS = 24;
    private static final int GOAL_FIELD_MAX_RADIUS = 40;
    private static final int DEFAULT_GOAL_FIELD_MAX_NODES = 5120;
    private static final int MIN_GOAL_FIELD_MAX_NODES = 256;
    private static final int MAX_GOAL_FIELD_MAX_NODES = 8192;
    private static final int GOAL_FIELD_PARTIAL_MIN_EXPANDED = 32;
    private static final double GOAL_FIELD_PARTIAL_MAX_H = 24.0;
    private static final long DEFAULT_TTL = 600L;

    public static final Path DECLINED = new Path(List.of(new Node(0, 0, 0)), BlockPos.ZERO, false);

    private static final Set<String> EXCLUDED = readExcluded();

    private static volatile boolean enabled = readBoolean(PROPERTY, true);
    private static volatile boolean smooth = readBoolean(PROPERTY + ".smooth", true);
    private static volatile boolean verify = readBoolean(PROPERTY + ".verify", false);
    private static volatile boolean compare = readBoolean(PROPERTY + ".compare", false);
    private static volatile boolean cache = readBoolean(PROPERTY + ".cache", true);
    private static volatile long cacheTtl = Math.max(1L, Long.getLong(PROPERTY + ".cacheTtl", DEFAULT_TTL));
    private static volatile boolean goalFieldEnabled = readBoolean(PROPERTY + ".goalfield", true);
    private static volatile boolean goalFieldPartialEnabled = readBoolean(PROPERTY + ".goalfield.partial", true);
    private static volatile boolean asyncGoalFieldEnabled = readBoolean(PROPERTY + ".async", true);
    private static volatile boolean distanceLodEnabled = readBoolean(PROPERTY + ".distanceLod", false);
    private static volatile int goalFieldSlots = clampInt(Integer.getInteger(PROPERTY + ".goalfield.slots", DEFAULT_GOAL_FIELD_SLOTS), MIN_GOAL_FIELD_SLOTS, MAX_GOAL_FIELD_SLOTS);
    private static volatile int goalFieldMaxNodes = clampInt(Integer.getInteger(PROPERTY + ".goalfield.maxNodes", DEFAULT_GOAL_FIELD_MAX_NODES), MIN_GOAL_FIELD_MAX_NODES, MAX_GOAL_FIELD_MAX_NODES);
    private static volatile double weight = readWeight();

    private static final ThreadLocal<Boolean> SHADOW = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Long> LAST_NANOS = ThreadLocal.withInitial(() -> 0L);

    private static final LongAdder calls = new LongAdder();
    private static final LongAdder declined = new LongAdder();
    private static final LongAdder sharedCalls = new LongAdder();
    private static final LongAdder memoHits = new LongAdder();
    private static final LongAdder goalFieldBuilds = new LongAdder();
    private static final LongAdder goalFieldPartialBuilds = new LongAdder();
    private static final LongAdder goalFieldAsyncBuilds = new LongAdder();
    private static final LongAdder goalFieldAsyncFallbacks = new LongAdder();
    private static final LongAdder goalFieldAsyncErrors = new LongAdder();
    private static final LongAdder goalFieldHits = new LongAdder();
    private static final LongAdder sharedOverflows = new LongAdder();
    private static final AtomicLong sharedRetired = new AtomicLong();
    private static final AtomicLong sharedRetiredInvalidations = new AtomicLong();
    private static final LongAdder expandedTotal = new LongAdder();
    private static final LongAdder cellsTotal = new LongAdder();
    private static final LongAdder nanosTotal = new LongAdder();
    private static final LongAdder errors = new LongAdder();
    private static final LongAdder overflows = new LongAdder();
    private static final LongAdder partials = new LongAdder();
    private static final LongAdder verified = new LongAdder();
    private static final LongAdder mismatches = new LongAdder();
    private static long compareRuns;
    private static long compareMineNanos;
    private static long compareVanillaNanos;
    private static long compareBothReached;
    private static long compareMineOnly;
    private static long compareVanillaOnly;
    private static long compareWorse;
    private static double compareRatioSum;
    private static double compareRatioMax;

    private static final class Engine {
        final JpsTerrain terrain;
        final WJps jps;

        Engine(int minY, int maxY) {
            terrain = new JpsTerrain(minY, maxY);
            jps = new WJps(terrain);
        }
    }

    private static final class Pool {
        final Config config = new Config();
        final double[] table = new double[JpsTerrain.TYPES.length];
        final Node[] verifyBuffer = new Node[32];
        final HashMap<Long, Engine> engines = new HashMap<>();

        Engine engine(int minY, int maxY) {
            return engines.computeIfAbsent(((long) minY << 32) ^ (maxY & 0xFFFFFFFFL), key -> new Engine(minY, maxY));
        }
    }

    private static final ThreadLocal<Pool> POOL = ThreadLocal.withInitial(Pool::new);

    private static final class Slot {
        final WeakReference<Level> level;
        final EntityType<?> type;
        final long fingerprint;
        final int minY, maxY;
        JpsTerrain terrain;
        SharedSearch search;

        long pausedUntil;

        long[] memoStart;
        long[] memoTarget;
        long[] memoLimA;
        long[] memoLimB;
        long[] memoWeight;
        WJps.Result[] memo;
        long memoEpoch = Long.MIN_VALUE;
        int memoFlip;

        GoalField[] goalFields;
        int[] gfTable;
        int gfMask;
        long[] hotTarget;
        long[] hotRules;
        long[] hotLastStart;
        long[] hotBestEnd;
        double[] hotBestH;
        boolean[] hotReached;
        int[] hotHits;
        long hotEpoch = Long.MIN_VALUE;
        int hotClock;
        long fieldClock;

        final ConcurrentLinkedQueue<AsyncGoalFieldWorker.Outcome> asyncCompleted = new ConcurrentLinkedQueue<>();
        long[] asyncInFlightTarget;
        long[] asyncInFlightRules;
        long asyncStateEpoch = Long.MIN_VALUE;
        int asyncInFlightCount;
        long[] syncFallbackTarget;
        long[] syncFallbackRules;
        int syncFallbackCount;

        final int invalRadius;

        Slot(Level level, EntityType<?> type, long fingerprint, int minY, int maxY, int invalRadius) {
            this.level = new WeakReference<>(level);
            this.type = type;
            this.fingerprint = fingerprint;
            this.minY = minY;
            this.maxY = maxY;
            this.invalRadius = invalRadius;
            this.terrain = new JpsTerrain(minY, maxY);
            this.search = new SharedSearch(terrain, invalRadius);
        }

        void rebuild() {
            retire(this);
            long use = search.lastUse;
            terrain = new JpsTerrain(minY, maxY);
            search = new SharedSearch(terrain, invalRadius);
            search.lastUse = use;
            clearMemo();
        }

        void clearMemo() {
            if (memo != null) java.util.Arrays.fill(memo, null);
            memoEpoch = Long.MIN_VALUE;
            memoFlip = 0;
            hotEpoch = Long.MIN_VALUE;
            if (goalFields != null) {
                for (GoalField f : goalFields) {
                    if (f != null) f.invalidate();
                }
            }
            if (gfTable != null) java.util.Arrays.fill(gfTable, 0);
            asyncCompleted.clear();
            asyncStateEpoch = Long.MIN_VALUE;
            asyncInFlightCount = 0;
            syncFallbackCount = 0;
        }

        void drainAsyncOutcomes(Level level, long currentEpoch, long currentRestartEpoch) {
            if (asyncStateEpoch != currentEpoch) {
                asyncStateEpoch = currentEpoch;
                asyncInFlightCount = 0;
                syncFallbackCount = 0;
            }
            AsyncGoalFieldWorker.Outcome out;
            while ((out = asyncCompleted.poll()) != null) {
                clearInFlight(out.targetKey, out.rulesKey);
                if (out.error != null) {
                    goalFieldAsyncErrors.increment();
                    long asyncErrs = goalFieldAsyncErrors.sum();
                    if (asyncErrs >= MAX_ERRORS && asyncGoalFieldEnabled) {
                        asyncGoalFieldEnabled = false;
                        Nephritis.LOGGER.error("Nephritis async GoalField disabled after {} worker errors; synchronous fallback active",
                            asyncErrs, out.error);
                    }
                }
                boolean validEpoch = out.epoch == currentEpoch
                    || (out.restartEpoch == currentRestartEpoch
                        && out.sectionStamp instanceof SectionVersionStamp stamp
                        && stamp.matches(level));
                if (!validEpoch) {
                    if (out.field != null) AsyncGoalFieldWorker.recycle(out.field);
                    continue;
                }
                if (out.fallbackNeeded || out.field == null) {
                    if (out.field != null) AsyncGoalFieldWorker.recycle(out.field);
                    goalFieldAsyncFallbacks.increment();
                    markSyncFallback(out.targetKey, out.rulesKey);
                } else {
                    out.field.epoch = currentEpoch;
                    installGoalField(out.field);
                    goalFieldBuilds.increment();
                    goalFieldAsyncBuilds.increment();
                    if (out.partial) goalFieldPartialBuilds.increment();
                    expandedTotal.add(out.field.expanded);
                }
            }
        }

        boolean isAsyncInFlight(long epoch, long target, long rules) {
            if (asyncStateEpoch != epoch || asyncInFlightTarget == null) return false;
            for (int i = 0; i < asyncInFlightCount; i++) {
                if (asyncInFlightTarget[i] == target && asyncInFlightRules[i] == rules) return true;
            }
            return false;
        }

        void markAsyncInFlight(long epoch, long target, long rules) {
            if (asyncStateEpoch != epoch) {
                asyncStateEpoch = epoch;
                asyncInFlightCount = 0;
                syncFallbackCount = 0;
            }
            if (asyncInFlightTarget == null) {
                asyncInFlightTarget = new long[ASYNC_TRACK_SLOTS];
                asyncInFlightRules = new long[ASYNC_TRACK_SLOTS];
            }
            if (asyncInFlightCount < ASYNC_TRACK_SLOTS) {
                asyncInFlightTarget[asyncInFlightCount] = target;
                asyncInFlightRules[asyncInFlightCount] = rules;
                asyncInFlightCount++;
            }
        }

        void clearInFlight(long target, long rules) {
            if (asyncInFlightTarget == null) return;
            for (int i = 0; i < asyncInFlightCount; i++) {
                if (asyncInFlightTarget[i] == target && asyncInFlightRules[i] == rules) {
                    int last = --asyncInFlightCount;
                    asyncInFlightTarget[i] = asyncInFlightTarget[last];
                    asyncInFlightRules[i] = asyncInFlightRules[last];
                    return;
                }
            }
        }

        boolean needsSyncFallback(long epoch, long target, long rules) {
            if (asyncStateEpoch != epoch || syncFallbackTarget == null) return false;
            for (int i = 0; i < syncFallbackCount; i++) {
                if (syncFallbackTarget[i] == target && syncFallbackRules[i] == rules) return true;
            }
            return false;
        }

        void markSyncFallback(long target, long rules) {
            if (syncFallbackTarget == null) {
                syncFallbackTarget = new long[ASYNC_TRACK_SLOTS];
                syncFallbackRules = new long[ASYNC_TRACK_SLOTS];
            }
            for (int i = 0; i < syncFallbackCount; i++) {
                if (syncFallbackTarget[i] == target && syncFallbackRules[i] == rules) return;
            }
            if (syncFallbackCount < ASYNC_TRACK_SLOTS) {
                syncFallbackTarget[syncFallbackCount] = target;
                syncFallbackRules[syncFallbackCount] = rules;
                syncFallbackCount++;
            }
        }

        private static int gfHash(long target, long rules, int mask) {
            long h = (target * 0x9E3779B97F4A7C15L) ^ Long.rotateLeft(rules * 0xBF58476D1CE4E5B9L, 21);
            h ^= (h >>> 33);
            return (int) h & mask;
        }

        private void rebuildGfTable() {
            if (goalFields == null) {
                gfTable = null;
                gfMask = 0;
                return;
            }
            int cap = goalFields.length;
            int tSize = 32;
            while (tSize < cap * 2) tSize <<= 1;
            if (gfTable == null || gfTable.length != tSize) {
                gfTable = new int[tSize];
                gfMask = tSize - 1;
            } else {
                java.util.Arrays.fill(gfTable, 0);
            }
            int mask = gfMask;
            for (int i = 0; i < cap; i++) {
                GoalField f = goalFields[i];
                if (f == null || f.epoch == Long.MIN_VALUE) continue;
                int slot = gfHash(f.targetKey, f.rulesKey, mask);
                while (gfTable[slot] != 0) slot = (slot + 1) & mask;
                gfTable[slot] = i + 1;
            }
        }

        void installGoalField(GoalField built) {
            int cap = goalFieldSlots;
            if (goalFields == null || goalFields.length != cap) {
                GoalField[] resized = new GoalField[cap];
                if (goalFields != null) {
                    System.arraycopy(goalFields, 0, resized, 0, Math.min(goalFields.length, cap));
                }
                goalFields = resized;
            }
            int idx = -1;
            long oldest = Long.MAX_VALUE;
            for (int i = 0; i < cap; i++) {
                GoalField f = goalFields[i];
                if (f != null && f.targetKey == built.targetKey && f.rulesKey == built.rulesKey) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                for (int i = 0; i < cap; i++) {
                    GoalField f = goalFields[i];
                    if (f == null || f.epoch == Long.MIN_VALUE) {
                        idx = i;
                        break;
                    }
                    if (f.lastUse < oldest) {
                        oldest = f.lastUse;
                        idx = i;
                    }
                }
            }
            GoalField evicted = goalFields[idx];
            built.lastUse = ++fieldClock;
            goalFields[idx] = built;
            rebuildGfTable();
            if (evicted != null && evicted != built) {
                AsyncGoalFieldWorker.recycle(evicted);
            }
        }

        GoalField findGoalField(Level level, long epoch, long restartEpoch, long target, long rulesKey) {
            int[] tbl = this.gfTable;
            if (goalFields == null || tbl == null) return null;
            int mask = this.gfMask;
            int limit = Math.min(goalFields.length, goalFieldSlots);
            int slot = gfHash(target, rulesKey, mask);
            while (true) {
                int e = tbl[slot];
                if (e == 0) return null;
                int i = e - 1;
                if (i < limit) {
                    GoalField f = goalFields[i];
                    if (f != null && f.targetKey == target && f.rulesKey == rulesKey) {
                        if (f.epoch == epoch) {
                            f.lastUse = ++fieldClock;
                            return f;
                        }
                        if (f.restartEpoch == restartEpoch
                            && f.sectionStamp instanceof SectionVersionStamp stamp
                            && stamp.matches(level)) {
                            f.epoch = epoch;
                            f.lastUse = ++fieldClock;
                            return f;
                        }
                        return null;
                    }
                }
                slot = (slot + 1) & mask;
            }
        }

        private static int hotBucket(long target, long rulesKey) {
            long h = (target * 0x9E3779B97F4A7C15L) ^ Long.rotateLeft(rulesKey * 0xBF58476D1CE4E5B9L, 19);
            h ^= (h >>> 33);
            return (int) h & (HOT_TRACKER_SLOTS - 1);
        }

        int findHotPromoteSlot(long epoch, long target, long rulesKey, long start) {
            if (hotEpoch != epoch || hotTarget == null) return -1;
            int base = hotBucket(target, rulesKey);
            for (int probe = 0; probe < 8; probe++) {
                int i = (base + probe) & (HOT_TRACKER_SLOTS - 1);
                if (hotHits[i] >= GOAL_FIELD_PROMOTE_HITS && hotTarget[i] == target && hotRules[i] == rulesKey
                    && hotLastStart[i] != start) {
                    return i;
                }
            }
            return -1;
        }

        void recordHotTarget(long epoch, long target, long rulesKey, long start,
                             boolean reached, long endCell, double bestH) {
            if (hotTarget == null) {
                hotTarget = new long[HOT_TRACKER_SLOTS];
                hotRules = new long[HOT_TRACKER_SLOTS];
                hotLastStart = new long[HOT_TRACKER_SLOTS];
                hotBestEnd = new long[HOT_TRACKER_SLOTS];
                hotBestH = new double[HOT_TRACKER_SLOTS];
                hotReached = new boolean[HOT_TRACKER_SLOTS];
                hotHits = new int[HOT_TRACKER_SLOTS];
                hotEpoch = epoch;
            } else if (hotEpoch != epoch) {
                java.util.Arrays.fill(hotHits, 0);
                hotEpoch = epoch;
            }
            int base = hotBucket(target, rulesKey);
            int empty = -1;
            for (int probe = 0; probe < 8; probe++) {
                int i = (base + probe) & (HOT_TRACKER_SLOTS - 1);
                if (hotHits[i] > 0 && hotTarget[i] == target && hotRules[i] == rulesKey) {
                    if (hotLastStart[i] != start) {
                        hotLastStart[i] = start;
                        hotHits[i]++;
                    }
                    if (reached) {
                        hotReached[i] = true;
                        hotBestH[i] = 0.0;
                    } else if (!hotReached[i] && bestH < hotBestH[i]) {
                        hotBestH[i] = bestH;
                        hotBestEnd[i] = endCell;
                    }
                    return;
                }
                if (hotHits[i] == 0 && empty < 0) empty = i;
            }
            int idx = empty >= 0 ? empty : ((base + (hotClock++ & 7)) & (HOT_TRACKER_SLOTS - 1));
            hotTarget[idx] = target;
            hotRules[idx] = rulesKey;
            hotLastStart[idx] = start;
            hotReached[idx] = reached;
            hotBestEnd[idx] = endCell;
            hotBestH[idx] = reached ? 0.0 : bestH;
            hotHits[idx] = 1;
        }

        GoalField acquireGoalField(long epoch, long target, long rulesKey) {
            int cap = goalFieldSlots;
            if (goalFields == null || goalFields.length != cap) {
                GoalField[] resized = new GoalField[cap];
                if (goalFields != null) {
                    System.arraycopy(goalFields, 0, resized, 0, Math.min(goalFields.length, cap));
                }
                goalFields = resized;
            }
            int chosenIdx = -1;
            long oldest = Long.MAX_VALUE;
            for (int i = 0; i < cap; i++) {
                GoalField f = goalFields[i];
                if (f != null && f.targetKey == target && f.rulesKey == rulesKey) {
                    chosenIdx = i;
                    break;
                }
            }
            if (chosenIdx < 0) {
                for (int i = 0; i < cap; i++) {
                    GoalField f = goalFields[i];
                    if (f == null) {
                        goalFields[i] = new GoalField();
                        chosenIdx = i;
                        break;
                    }
                    if (f.epoch != epoch) {
                        chosenIdx = i;
                        break;
                    }
                    if (f.lastUse < oldest) {
                        oldest = f.lastUse;
                        chosenIdx = i;
                    }
                }
            }
            GoalField chosen = goalFields[chosenIdx];
            chosen.epoch = epoch;
            chosen.targetKey = target;
            chosen.rulesKey = rulesKey;
            chosen.lastUse = ++fieldClock;
            rebuildGfTable();
            return chosen;
        }

        WJps.Result recall(long epoch, long start, long target, long limA, long limB, long weightBits) {
            if (memoEpoch != epoch) {
                if (memo != null) java.util.Arrays.fill(memo, null);
                memoEpoch = epoch;
                return null;
            }
            if (memo == null) return null;
            int base = bucket(start, target, limA, limB, weightBits) << 1;
            WJps.Result r0 = memo[base];
            if (r0 != null && memoStart[base] == start && memoTarget[base] == target
                && memoLimA[base] == limA && memoLimB[base] == limB && memoWeight[base] == weightBits) {
                return r0;
            }
            int s1 = base + 1;
            WJps.Result r1 = memo[s1];
            if (r1 != null && memoStart[s1] == start && memoTarget[s1] == target
                && memoLimA[s1] == limA && memoLimB[s1] == limB && memoWeight[s1] == weightBits) {
                return r1;
            }
            return null;
        }

        void remember(long epoch, long start, long target, long limA, long limB, long weightBits, WJps.Result r) {
            if (memo == null) {
                memoStart = new long[MEMO_SLOTS];
                memoTarget = new long[MEMO_SLOTS];
                memoLimA = new long[MEMO_SLOTS];
                memoLimB = new long[MEMO_SLOTS];
                memoWeight = new long[MEMO_SLOTS];
                memo = new WJps.Result[MEMO_SLOTS];
                memoEpoch = epoch;
            } else if (memoEpoch != epoch) {
                java.util.Arrays.fill(memo, null);
                memoEpoch = epoch;
            }
            int base = bucket(start, target, limA, limB, weightBits) << 1;
            int idx = memo[base] == null ? base : memo[base + 1] == null ? base + 1 : base + (memoFlip++ & 1);
            memoStart[idx] = start;
            memoTarget[idx] = target;
            memoLimA[idx] = limA;
            memoLimB[idx] = limB;
            memoWeight[idx] = weightBits;
            memo[idx] = r;
        }

        private static int bucket(long start, long target, long limA, long limB, long weightBits) {
            long h = start * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(target, 21) * 0xBF58476D1CE4E5B9L
                ^ limA ^ Long.rotateLeft(limB, 13) ^ weightBits;
            h ^= (h >>> 33);
            return (int) h & MEMO_MASK;
        }
    }

    private static final ArrayList<Slot> SLOTS = new ArrayList<>();

    private static Slot slotIfPresent(Level level, EntityType<?> type, long fingerprint, int minY, int maxY) {
        synchronized (SLOTS) {
            for (int i = SLOTS.size() - 1; i >= 0; i--) {
                Slot s = SLOTS.get(i);
                Level l = s.level.get();
                if (l == null) {
                    retire(SLOTS.remove(i));
                    continue;
                }
                if (l == level && s.type == type && s.fingerprint == fingerprint && s.minY == minY && s.maxY == maxY) {
                    return s;
                }
            }
            return null;
        }
    }

    private static Slot slot(Level level, EntityType<?> type, long fingerprint, int minY, int maxY, long now, int invalRadius) {
        synchronized (SLOTS) {
            Slot found = null;
            Slot oldest = null;
            for (int i = SLOTS.size() - 1; i >= 0; i--) {
                Slot s = SLOTS.get(i);
                Level l = s.level.get();
                if (l == null) {
                    retire(SLOTS.remove(i));
                    continue;
                }
                if (l == level && s.type == type && s.fingerprint == fingerprint && s.minY == minY && s.maxY == maxY) found = s;
                if (oldest == null || s.search.lastUse < oldest.search.lastUse) oldest = s;
            }
            if (found != null) return found;
            if (SLOTS.size() >= MAX_SHARED && oldest != null) {
                SLOTS.remove(oldest);
                retire(oldest);
            }
            trimShared();
            Slot created = new Slot(level, type, fingerprint, minY, maxY, invalRadius);
            SLOTS.add(created);
            return created;
        }
    }

    private static void trimShared() {
        while (!SLOTS.isEmpty()) {
            int total = 0;
            Slot oldest = null;
            for (Slot s : SLOTS) {
                total += s.search.blocks();
                if (oldest == null || s.search.lastUse < oldest.search.lastUse) oldest = s;
            }
            if (total <= MAX_SHARED_BLOCKS) return;
            SLOTS.remove(oldest);
            retire(oldest);
        }
    }

    private static void retire(Slot s) {
        sharedRetired.addAndGet(s.search.resets);
        sharedRetiredInvalidations.addAndGet(s.search.invalidations);
    }

    private static void dropShared() {
        synchronized (SLOTS) {
            for (Slot s : SLOTS) retire(s);
            SLOTS.clear();
        }
    }

    private JpsPathEngine() {}

    public static Path findCachedNoRegion(NodeEvaluator evaluator, int maxVisitedNodes, Mob mob,
                                          Set<BlockPos> targets, float maxRange, int reach, float multiplier) {
        if (!enabled || !cache || verify || compare || isShadow()
            || evaluator == null || mob == null || targets == null
            || targets.size() != 1 || evaluator.getClass() != WalkNodeEvaluator.class) {
            return DECLINED;
        }
        Level level = mob.level();
        MinecraftServer server = level.getServer();
        if (server == null || level.isClientSide()) return DECLINED;
        if (!EXCLUDED.isEmpty() && EXCLUDED.contains(EntityType.getKey(mob.getType()).toString())) return DECLINED;
        if (mob.maxUpStep() >= 2.0F) return DECLINED;
        int footprint = Math.max((int) Math.floor(mob.getBbWidth() + 1.0F), (int) Math.floor(mob.getBbHeight() + 1.0F));
        if (footprint > SharedSearch.MAX_INVAL_RADIUS) return DECLINED;
        if (!mob.onGround() || mob.isInWater() || mob.isInLava()) return DECLINED;

        long t0 = NephritisProfiler.start();
        try {
            BlockPos at = mob.blockPosition();
            BlockState atState = level.getBlockState(at);
            if (mob.canStandOnFluid(atState.getFluidState())) return DECLINED;

            Pool pool = POOL.get();
            WalkNodeEvaluator walk = (WalkNodeEvaluator) evaluator;
            long kind = JpsTerrain.scanLevel(walk, level, at, atState, mob, pool.table);
            if (JpsTerrain.walksPartialCollision(pool.table) || pool.table[JpsTerrain.WALKABLE_ORD] < 0.0D) {
                return DECLINED;
            }

            //? if >=1.21.4 {
            /*final int minY = level.getMinY();
            final int maxY = level.getMaxY();
            *///? } else {
            final int minY = level.getMinBuildHeight();
            final int maxY = level.getMaxBuildHeight() - 1;
            //? }
            Slot slot = slotIfPresent(level, mob.getType(), kind, minY, maxY);
            if (slot == null) return DECLINED;

            Config config = pool.config;
            limits(config, mob);
            config.hWeight = weight;
            int budget = Math.max(1, (int) ((float) maxVisitedNodes * multiplier));
            if (distanceLodEnabled) {
                budget = applyDistanceLod(level, mob, budget);
            }
            config.maxNodes = budget;
            config.maxRange = maxRange;
            config.reach = reach;

            boolean memoable = isMemoable(config);
            boolean fieldEligible = goalFieldEnabled && isGoalFieldEligible(config);
            if (!memoable && !fieldEligible) return DECLINED;

            int sx = at.getX();
            int sy = Mth.floor(mob.getY() + 0.5D);
            int sz = at.getZ();
            BlockPos target = targets.iterator().next();
            long startKey = Pos.pack(sx, sy, sz);
            long targetKey = Pos.pack(target.getX(), target.getY(), target.getZ());
            long limA = memoable ? limitsKeyA(config) : 0L;
            long limB = memoable ? limitsKeyB(config) : 0L;
            long weightBits = memoable ? Double.doubleToRawLongBits(config.hWeight) : 0L;
            long rulesKey = fieldEligible ? goalFieldRulesKey(config) : 0L;
            long partialRulesKey = fieldEligible ? canonicalPartialRulesKey(config) : 0L;
            long now = ServerTickClock.gameTime(level);

            synchronized (slot) {
                if (slot.pausedUntil - now > cacheTtl) slot.pausedUntil = 0L;
                if (now < slot.pausedUntil || slot.search.blocks() == 0) return DECLINED;
                me.nakoulaf4.nephritis.pathfinding.jps.ChangeLog log = ((ChangeLogHolder) level).nephritis$pathChangeLog();
                slot.search.open(log, now, cacheTtl);
                long epoch = slot.search.epoch();
                long restartEpoch = slot.search.restartEpoch();
                slot.drainAsyncOutcomes(level, epoch, restartEpoch);

                int startCode = slot.search.cellIfCached(sx, sy, sz);
                if (startCode != JpsTerrain.PLAIN) return DECLINED;

                boolean hitMemo = false;
                boolean hitField = false;
                WJps.Result result = memoable ? slot.recall(epoch, startKey, targetKey, limA, limB, weightBits) : null;
                if (result != null) {
                    hitMemo = true;
                } else if (fieldEligible) {
                    GoalField field = slot.findGoalField(level, epoch, restartEpoch, targetKey, rulesKey);
                    if (field == null && config.reach <= 1) {
                        GoalField pf = slot.findGoalField(level, epoch, restartEpoch, targetKey, partialRulesKey);
                        if (pf != null && pf.partial && pf.bestH > config.reach + 0.5) {
                            field = pf;
                        }
                    }
                    if (field != null) {
                        result = field.extract(sx, sy, sz, config.maxRange, config.maxNodes);
                        if (result != null) {
                            hitField = true;
                        }
                    }
                }
                if (result == null || result.path.length == 0) return DECLINED;

                Path path = convertCachedOnly(sx, sy, sz, slot.search, slot.terrain, pool.table, result, target);
                if (path == null) return DECLINED;

                calls.increment();
                sharedCalls.increment();
                if (hitMemo) {
                    memoHits.increment();
                } else if (hitField) {
                    goalFieldHits.increment();
                    if (memoable) slot.remember(epoch, startKey, targetKey, limA, limB, weightBits, result);
                }
                long elapsed = Math.max(0L, System.nanoTime() - t0);
                LAST_NANOS.set(elapsed);
                nanosTotal.add(elapsed);
                NephritisProfiler.record(NephritisProfiler.Bucket.PATHFINDING, t0);
                return path;
            }
        } catch (RuntimeException ignored) {
            return DECLINED;
        }
    }

    private static Path convertCachedOnly(int sx, int sy, int sz, SharedSearch shared, JpsTerrain terrain,
                                          double[] malusTable, WJps.Result result, BlockPos target) {
        long[] cells = result.path;
        int n = cells.length;
        Node[] nodes = new Node[n];
        boolean[] plain = new boolean[n];
        long[] packed = new long[n];
        Node start = new Node(sx, sy, sz);
        start.type = JpsTerrain.typeOf(JpsTerrain.PLAIN);
        start.costMalus = (float) malusTable[JpsTerrain.WALKABLE_ORD];
        nodes[0] = start;
        plain[0] = true;
        packed[0] = BlockPos.asLong(sx, sy, sz);
        for (int i = 1; i < n; i++) {
            int x = Pos.x(cells[i]);
            int y = Pos.y(cells[i]);
            int z = Pos.z(cells[i]);
            int code = shared.cellIfCached(x, y, z);
            if (code == CellCache.UNCACHED) return null;
            Node node = new Node(x, y, z);
            node.type = JpsTerrain.typeOf(code);
            node.costMalus = code > 0 ? (float) terrain.malus(code - 1) : 0.0F;
            nodes[i] = node;
            plain[i] = terrain.isPlain(code);
            packed[i] = BlockPos.asLong(x, y, z);
        }

        List<Node> list;
        if (smooth && n >= 3) {
            boolean[] uncached = new boolean[1];
            int[] keep = PathSmoother.smooth(packed, plain, (from, to) -> {
                if (BlockPos.getY(from) != BlockPos.getY(to)) return false;
                int code = shared.cellIfCached(BlockPos.getX(to), BlockPos.getY(to), BlockPos.getZ(to));
                if (code == CellCache.UNCACHED) {
                    uncached[0] = true;
                    return false;
                }
                return terrain.isPlain(code);
            });
            if (uncached[0]) return null;
            list = new ArrayList<>(keep.length);
            for (int index : keep) list.add(nodes[index]);
        } else {
            list = new ArrayList<>(n);
            for (Node node : nodes) list.add(node);
        }
        return new Path(list, target, result.reached);
    }

    public static Path find(NodeEvaluator evaluator, int maxVisitedNodes, PathNavigationRegion region,
                            Mob mob, Set<BlockPos> targets, float maxRange, int reach, float multiplier) {
        calls.increment();
        if (!enabled || evaluator == null || region == null || mob == null || targets == null
            || targets.size() != 1 || evaluator.getClass() != WalkNodeEvaluator.class) return decline();

        Level level = mob.level();
        MinecraftServer server = level.getServer();
        if (server == null || level.isClientSide()) return decline();
        if (!EXCLUDED.isEmpty() && EXCLUDED.contains(EntityType.getKey(mob.getType()).toString())) return decline();

        long t0 = NephritisProfiler.start();
        try {
            return search((WalkNodeEvaluator) evaluator, maxVisitedNodes, region, mob,
                targets.iterator().next(), maxRange, reach, multiplier);
        } catch (JpsTerrain.Overflow e) {
            overflows.increment();
            return decline();
        } catch (RuntimeException e) {
            onError(e);
            return decline();
        } finally {
            long elapsed = Math.max(0L, System.nanoTime() - t0);
            LAST_NANOS.set(elapsed);
            nanosTotal.add(elapsed);
            NephritisProfiler.record(NephritisProfiler.Bucket.PATHFINDING, t0);
        }
    }

    private static Path decline() {
        declined.increment();
        return DECLINED;
    }

    private static synchronized void onError(RuntimeException e) {
        errors.increment();
        long errCount = errors.sum();
        if (errCount <= MAX_ERRORS) {
            Nephritis.LOGGER.error("Nephritis pathfinding failed, vanilla pathfinder used for this request", e);
        }
        if (errCount >= MAX_ERRORS && enabled) {
            enabled = false;
            dropShared();
            Nephritis.LOGGER.error("Nephritis pathfinding disabled after {} errors; vanilla pathfinder is used. "
                + "Fix the cause, then run /nephritis pathfinding reset", errCount);
        }
    }

    private static Path search(WalkNodeEvaluator walk, int maxVisitedNodes, PathNavigationRegion region,
                               Mob mob, BlockPos target, float range, int reach, float multiplier) {
        float stepHeight = mob.maxUpStep();

        if (stepHeight >= 2.0F) return decline();
        Level level = mob.level();
        Pool pool = POOL.get();
        int footprint = Math.max((int) Math.floor(mob.getBbWidth() + 1.0F), (int) Math.floor(mob.getBbHeight() + 1.0F));
        PathNavigationRegion view = region;

        walk.prepare(view, mob);
        JpsTerrain terrain = null;
        try {
            Node start = walk.getStart();
            if (start == null) return null;

            if (JpsTerrain.partialCollision(start.type)) {
                partials.increment();
                return decline();
            }

            double w = weight;
            Config config = pool.config;
            limits(config, mob);
            config.hWeight = w;
            int budget = Math.max(1, (int) ((float) maxVisitedNodes * multiplier));
            if (distanceLodEnabled) {
                budget = applyDistanceLod(level, mob, budget);
            }
            config.maxNodes = budget;
            config.maxRange = range;
            config.reach = reach;
            long kind = JpsTerrain.scan(walk, view, mob, pool.table);
            if (JpsTerrain.walksPartialCollision(pool.table)) {
                partials.increment();
                return decline();
            }

            //? if >=1.21.4 {
            /*final int minY = level.getMinY();
            final int maxY = level.getMaxY();
            *///? } else {
            final int minY = level.getMinBuildHeight();
            final int maxY = level.getMaxBuildHeight() - 1;
            //? }
            WJps jps = null;
            WJps.Result result = null;
            SharedSearch shared = null;
            boolean fromMemo = false;
            if (cache && footprint <= SharedSearch.MAX_INVAL_RADIUS) {
                long now = ServerTickClock.gameTime(level);
                Slot slot = slot(level, mob.getType(), kind, minY, maxY, now, Math.max(SharedSearch.INVAL_RADIUS, footprint));
                synchronized (slot) {
                    if (slot.pausedUntil - now > cacheTtl) slot.pausedUntil = 0L;
                    if (now >= slot.pausedUntil) {
                        me.nakoulaf4.nephritis.pathfinding.jps.ChangeLog log = ((ChangeLogHolder) level).nephritis$pathChangeLog();
                        slot.search.open(log, now, cacheTtl);
                        terrain = slot.terrain;
                        terrain.bind(walk, view, mob, pool.table);
                        boolean memoable = !verify && isMemoable(config);
                        boolean fieldEligible = goalFieldEnabled && isGoalFieldEligible(config);
                        long startKey = (memoable || fieldEligible) ? Pos.pack(start.x, start.y, start.z) : 0L;
                        long targetKey = (memoable || fieldEligible) ? Pos.pack(target.getX(), target.getY(), target.getZ()) : 0L;
                        long limA = memoable ? limitsKeyA(config) : 0L;
                        long limB = memoable ? limitsKeyB(config) : 0L;
                        long weightBits = memoable ? Double.doubleToRawLongBits(config.hWeight) : 0L;
                        long rulesKey = fieldEligible ? goalFieldRulesKey(config) : 0L;
                        long partialRulesKey = fieldEligible ? canonicalPartialRulesKey(config) : 0L;
                        long epoch = slot.search.epoch();
                        long restartEpoch = slot.search.restartEpoch();
                        slot.drainAsyncOutcomes(level, epoch, restartEpoch);
                        WJps.Result remembered = memoable ? slot.recall(epoch, startKey, targetKey, limA, limB, weightBits) : null;
                        try {
                            if (remembered != null) {
                                result = remembered;
                                fromMemo = true;
                                memoHits.increment();
                            } else {
                                if (fieldEligible) {
                                    GoalField field = slot.findGoalField(level, epoch, restartEpoch, targetKey, rulesKey);
                                    if (field == null && config.reach <= 1) {
                                        GoalField pf = slot.findGoalField(level, epoch, restartEpoch, targetKey, partialRulesKey);
                                        if (pf != null && pf.partial && pf.bestH > config.reach + 0.5) {
                                            field = pf;
                                        }
                                    }
                                    if (field == null) {
                                        long promoteRules = rulesKey;
                                        int hotIdx = slot.findHotPromoteSlot(epoch, targetKey, rulesKey, startKey);
                                        if (hotIdx < 0 && config.reach <= 1) {
                                            hotIdx = slot.findHotPromoteSlot(epoch, targetKey, partialRulesKey, startKey);
                                            if (hotIdx >= 0) promoteRules = partialRulesKey;
                                        }
                                        if (hotIdx >= 0) {
                                            boolean promoteReached = slot.hotReached[hotIdx];
                                            long promoteBestEnd = slot.hotBestEnd[hotIdx];
                                            long storeRules = (!promoteReached && config.reach <= 1 && slot.hotBestH[hotIdx] > 2.0)
                                                ? partialRulesKey : promoteRules;
                                            int fieldRadius = Math.min(Math.max((int) Math.ceil(config.maxRange), GOAL_FIELD_MIN_RADIUS), GOAL_FIELD_MAX_RADIUS);
                                            int stampPad = fieldRadius + 2;
                                            SectionVersionStamp fieldStamp = SectionVersionStamp.capture(
                                                level,
                                                target.getX() - stampPad, target.getY() - stampPad, target.getZ() - stampPad,
                                                target.getX() + stampPad, target.getY() + stampPad, target.getZ() + stampPad
                                            );
                                            boolean tryAsync = asyncGoalFieldEnabled
                                                && slot.search.blocks() > 0
                                                && !slot.needsSyncFallback(epoch, targetKey, storeRules);
                                            boolean submittedAsync = false;
                                            if (tryAsync) {
                                                if (slot.isAsyncInFlight(epoch, targetKey, storeRules)) {
                                                    submittedAsync = true;
                                                } else {
                                                    CellCache snap = slot.search.snapshot(target.getX(), target.getY(), target.getZ(), fieldRadius);
                                                    if (AsyncGoalFieldWorker.submit(
                                                        snap, epoch, restartEpoch, fieldStamp, targetKey, storeRules,
                                                        target.getX(), target.getY(), target.getZ(),
                                                        !promoteReached,
                                                        Pos.x(promoteBestEnd), Pos.y(promoteBestEnd), Pos.z(promoteBestEnd),
                                                        config, fieldRadius, goalFieldMaxNodes,
                                                        slot.asyncCompleted::add
                                                    )) {
                                                        slot.markAsyncInFlight(epoch, targetKey, storeRules);
                                                        submittedAsync = true;
                                                    } else {
                                                        goalFieldAsyncFallbacks.increment();
                                                    }
                                                }
                                            }
                                            if (!submittedAsync) {
                                                int pad = fieldRadius + 8;
                                                PathNavigationRegion fieldView = new PathNavigationRegion(
                                                    level, target.offset(-pad, -pad, -pad), target.offset(pad, pad, pad));
                                                field = slot.acquireGoalField(epoch, targetKey, storeRules);
                                                walk.done();
                                                walk.prepare(fieldView, mob);
                                                terrain.bind(walk, fieldView, mob, pool.table);
                                                try {
                                                    if (promoteReached) {
                                                        slot.search.buildGoalField(field, target.getX(), target.getY(), target.getZ(),
                                                            config, fieldRadius, goalFieldMaxNodes);
                                                    } else {
                                                        slot.search.buildPartialGoalField(field, target.getX(), target.getY(), target.getZ(),
                                                            Pos.x(promoteBestEnd), Pos.y(promoteBestEnd), Pos.z(promoteBestEnd),
                                                            config, fieldRadius, goalFieldMaxNodes);
                                                        goalFieldPartialBuilds.increment();
                                                    }
                                                    field.epoch = slot.search.epoch();
                                                    field.restartEpoch = slot.search.restartEpoch();
                                                    field.sectionStamp = fieldStamp;
                                                } finally {
                                                    walk.done();
                                                    walk.prepare(view, mob);
                                                    terrain.bind(walk, view, mob, pool.table);
                                                }
                                                goalFieldBuilds.increment();
                                                expandedTotal.add(field.expanded);
                                                cellsTotal.add(field.terrainCalls);
                                            }
                                        }
                                    }
                                    if (field != null) {
                                        WJps.Result extracted = field.extract(start.x, start.y, start.z, config.maxRange, config.maxNodes);
                                        if (extracted != null) {
                                            result = extracted;
                                            fromMemo = true;
                                            goalFieldHits.increment();
                                            if (memoable) slot.remember(slot.search.epoch(), startKey, targetKey, limA, limB, weightBits, result);
                                        }
                                    }
                                }
                                if (result == null) {
                                    result = slot.search.search(start.x, start.y, start.z, target.getX(), target.getY(), target.getZ(), config);
                                    long postEpoch = slot.search.epoch();
                                    if (memoable) slot.remember(postEpoch, startKey, targetKey, limA, limB, weightBits, result);
                                    if (fieldEligible) {
                                        if (result.reached) {
                                            slot.recordHotTarget(postEpoch, targetKey, rulesKey, startKey, true, 0L, 0.0);
                                        } else if (goalFieldPartialEnabled && result.path.length > 0 && result.expanded >= GOAL_FIELD_PARTIAL_MIN_EXPANDED) {
                                            long endCell = result.path[result.path.length - 1];
                                            double h = Pos.h(
                                                target.getX() - Pos.x(endCell),
                                                target.getY() - Pos.y(endCell),
                                                target.getZ() - Pos.z(endCell)
                                            );
                                            if (h > 0.0 && h <= GOAL_FIELD_PARTIAL_MAX_H) {
                                                long recRules = (config.reach <= 1 && h > 2.0) ? partialRulesKey : rulesKey;
                                                slot.recordHotTarget(postEpoch, targetKey, recRules, startKey, false, endCell, h);
                                            }
                                        }
                                    }
                                }
                            }
                            jps = slot.search.searcher();
                            shared = slot.search;
                            sharedCalls.increment();
                            if (!fromMemo && result != null) {
                                expandedTotal.add(result.expanded);
                                cellsTotal.add(result.terrainCalls);
                            }
                            if (result != null) {
                                if (result.path.length == 0) return decline();
                                if (verify && !verifyPath(walk, start, jps, result, target, reach, mob, pool.verifyBuffer)) {
                                    shared.distrust();
                                    return decline();
                                }
                                return convert(start, jps, terrain, result, target);
                            }
                        } catch (JpsTerrain.Overflow e) {
                            slot.rebuild();
                            slot.pausedUntil = now + cacheTtl;
                            sharedOverflows.increment();
                            result = null;
                        } catch (RuntimeException e) {
                            slot.search.distrust();
                            slot.clearMemo();
                            throw e;
                        } finally {
                            if (terrain != null) {
                                terrain.unbind();
                                terrain = null;
                            }
                        }
                    }
                }
            }
            Engine engine = pool.engine(minY, maxY);
            terrain = engine.terrain;
            terrain.resetClasses();
            terrain.bind(walk, view, mob, pool.table);
            result = engine.jps.search(start.x, start.y, start.z, target.getX(), target.getY(), target.getZ(), config);
            jps = engine.jps;
            expandedTotal.add(result.expanded);
            cellsTotal.add(result.terrainCalls);
            if (result.path.length == 0) return decline();
            if (verify && !verifyPath(walk, start, jps, result, target, reach, mob, pool.verifyBuffer)) {
                return decline();
            }
            return convert(start, jps, terrain, result, target);
        } finally {
            if (terrain != null) terrain.unbind();
            walk.done();
        }
    }

    private static boolean isMemoable(Config c) {
        return (c.reach & ~0xFFFF) == 0 && (c.maxFall & ~0xFFFF) == 0
            && (c.maxStepUp & ~0xFFFF) == 0 && (c.jump16 & ~0xFFFF) == 0;
    }

    private static boolean isGoalFieldEligible(Config c) {
        return c.maxNodes >= GOAL_FIELD_MIN_BUDGET
            && c.reach >= 0 && c.reach <= 4
            && c.maxStepUp >= 0 && c.maxStepUp <= 1
            && c.maxFall >= 0 && (c.maxFall & ~0xFFFF) == 0
            && (c.jump16 & ~0xFFFF) == 0;
    }

    private static long goalFieldRulesKey(Config c) {
        return ((long) (c.reach & 0x7FFF) << 48)
            | ((long) (c.maxFall & 0xFFFF) << 32)
            | ((long) (c.maxStepUp & 0xFFFF) << 16)
            | (c.jump16 & 0xFFFFL);
    }

    private static long canonicalPartialRulesKey(Config c) {
        return (1L << 63)
            | ((long) (c.maxFall & 0xFFFF) << 32)
            | ((long) (c.maxStepUp & 0xFFFF) << 16)
            | (c.jump16 & 0xFFFFL);
    }

    private static long limitsKeyA(Config c) {
        return ((long) c.maxNodes << 32) | ((long) (c.reach & 0xFFFF) << 16) | (c.maxFall & 0xFFFFL);
    }

    private static long limitsKeyB(Config c) {
        return ((long) Float.floatToRawIntBits((float) c.maxRange) << 32)
            | ((long) (c.maxStepUp & 0xFFFF) << 16)
            | (c.jump16 & 0xFFFFL);
    }

    static void limits(Config config, Mob mob) {
        config.maxStepUp = 1;
        config.jump16 = (int) Math.floor(16.0D * Math.max(1.125D, (double) mob.maxUpStep()));
        config.maxFall = mob.getMaxFallDistance();
    }

    private static Path convert(Node start, WJps jps, JpsTerrain terrain, WJps.Result result, BlockPos target) {
        long[] cells = result.path;
        int n = cells.length;
        Node[] nodes = new Node[n];
        boolean[] plain = new boolean[n];
        long[] packed = new long[n];
        nodes[0] = start;
        packed[0] = BlockPos.asLong(start.x, start.y, start.z);
        for (int i = 1; i < n; i++) {
            int x = Pos.x(cells[i]);
            int y = Pos.y(cells[i]);
            int z = Pos.z(cells[i]);
            int code = jps.cellAt(x, y, z);
            Node node = new Node(x, y, z);
            node.type = JpsTerrain.typeOf(code);
            node.costMalus = code > 0 ? (float) terrain.malus(code - 1) : 0.0F;
            nodes[i] = node;
            plain[i] = terrain.isPlain(code);
            packed[i] = BlockPos.asLong(x, y, z);
        }

        List<Node> list;
        if (smooth && n >= 3) {
            int[] keep = PathSmoother.smooth(packed, plain, (from, to) ->
                BlockPos.getY(from) == BlockPos.getY(to)
                    && terrain.isPlain(jps.cellAt(BlockPos.getX(to), BlockPos.getY(to), BlockPos.getZ(to))));
            list = new ArrayList<>(keep.length);
            for (int index : keep) list.add(nodes[index]);
        } else {
            list = new ArrayList<>(n);
            for (Node node : nodes) list.add(node);
        }
        return new Path(list, target, result.reached);
    }

    private static boolean verifyPath(WalkNodeEvaluator walk, Node start, WJps jps, WJps.Result result, BlockPos target,
                                      int reach, Mob mob, Node[] verifyBuffer) {
        verified.increment();
        long[] cells = result.path;
        if (Pos.x(cells[0]) != start.x || Pos.y(cells[0]) != start.y || Pos.z(cells[0]) != start.z) {
            return mismatch(mob, 0, cells, "the path does not begin at the vanilla start node");
        }
        Node previous = start;
        for (int i = 1; i < cells.length; i++) {
            int count = walk.getNeighbors(verifyBuffer, previous);
            int x = Pos.x(cells[i]);
            int y = Pos.y(cells[i]);
            int z = Pos.z(cells[i]);
            Node next = null;
            for (int k = 0; k < count; k++) {
                Node candidate = verifyBuffer[k];
                if (candidate.x == x && candidate.y == y && candidate.z == z) {
                    next = candidate;
                    break;
                }
            }
            if (next == null) return mismatch(mob, i, cells, "vanilla has no such move");
            //? if >=1.21.1 {
            /*PathType mine = JpsTerrain.typeOf(jps.cellAt(x, y, z));
            *///? } else {
            BlockPathTypes mine = JpsTerrain.typeOf(jps.cellAt(x, y, z));
            //? }
            if (next.type != mine) {
                return mismatch(mob, i, cells, "path type: vanilla " + next.type + ", engine " + mine);
            }
            previous = next;
        }
        if (result.reached) {
            long last = cells[cells.length - 1];
            int distance = Math.abs(Pos.x(last) - target.getX()) + Math.abs(Pos.y(last) - target.getY())
                + Math.abs(Pos.z(last) - target.getZ());
            if (distance > reach) return mismatch(mob, cells.length - 1, cells, "reached, but " + distance + " > reach " + reach);
        }
        return true;
    }

    private static boolean mismatch(Mob mob, int step, long[] cells, String reason) {
        mismatches.increment();
        if (mismatches.sum() <= MAX_LOGGED_MISMATCHES) {
            long from = cells[Math.max(0, step - 1)];
            long to = cells[step];
            Nephritis.LOGGER.warn("Nephritis pathfinding verify: {} at step {}/{}, {} {},{},{} -> {},{},{}; vanilla answers this request",
                reason, step, cells.length - 1, EntityType.getKey(mob.getType()),
                Pos.x(from), Pos.y(from), Pos.z(from), Pos.x(to), Pos.y(to), Pos.z(to));
        }
        return false;
    }

    public static boolean isComparing() {
        return compare && enabled;
    }

    public static boolean isShadow() {
        return SHADOW.get();
    }

    public static void beginShadow() {
        SHADOW.set(Boolean.TRUE);
    }

    public static void endShadow() {
        SHADOW.remove();
    }

    public static long lastNanos() {
        return LAST_NANOS.get();
    }

    public static synchronized void recordComparison(Path mine, Path vanilla, long mineNanos, long vanillaNanos) {
        compareRuns++;
        compareMineNanos += mineNanos;
        compareVanillaNanos += vanillaNanos;
        boolean m = mine != null && mine.canReach();
        boolean v = vanilla != null && vanilla.canReach();
        if (m && v) {
            compareBothReached++;
            double cv = cost(vanilla);
            if (cv > 1.0E-9) {
                double ratio = cost(mine) / cv;
                compareRatioSum += ratio;
                compareRatioMax = Math.max(compareRatioMax, ratio);
                if (ratio > 1.05) compareWorse++;
            }
        } else if (m) {
            compareMineOnly++;
        } else if (v) {
            compareVanillaOnly++;
        }
    }

    private static double cost(Path path) {
        double total = 0.0;
        for (int i = 1; i < path.getNodeCount(); i++) {
            Node from = path.getNode(i - 1);
            Node to = path.getNode(i);
            total += from.distanceTo(to) + Math.max(0.0F, to.costMalus);
        }
        return total;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (!value) {
            dropShared();
        }
        Nephritis.LOGGER.debug("Nephritis pathfinding {}", value ? "enabled" : "disabled");
    }

    public static boolean isCache() {
        return cache;
    }

    public static void setCache(boolean value) {
        cache = value;
        if (!value) dropShared();
    }

    public static void clearCache() {
        dropShared();
    }

    public static boolean isSmooth() {
        return smooth;
    }

    public static void setSmooth(boolean value) {
        smooth = value;
    }

    public static boolean isVerify() {
        return verify;
    }

    public static void setVerify(boolean value) {
        verify = value;
    }

    public static boolean isCompare() {
        return compare;
    }

    public static void setCompare(boolean value) {
        compare = value;
    }

    public static double getWeight() {
        return weight;
    }

    public static void setWeight(double value) {
        weight = Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, value));
    }

    public static long getCacheTtl() {
        return cacheTtl;
    }

    public static void setCacheTtl(long ticks) {
        cacheTtl = Math.max(1L, Math.min(6000L, ticks));
    }

    public static boolean isGoalFieldEnabled() {
        return goalFieldEnabled;
    }

    public static void setGoalFieldEnabled(boolean value) {
        goalFieldEnabled = value;
        if (!value) {
            synchronized (SLOTS) {
                for (Slot s : SLOTS) {
                    synchronized (s) {
                        s.clearMemo();
                    }
                }
            }
        }
    }

    public static boolean isGoalFieldPartialEnabled() {
        return goalFieldPartialEnabled;
    }

    public static void setGoalFieldPartialEnabled(boolean value) {
        if (goalFieldPartialEnabled != value) {
            goalFieldPartialEnabled = value;
            if (!value) {
                synchronized (SLOTS) {
                    for (Slot s : SLOTS) {
                        synchronized (s) {
                            s.clearMemo();
                        }
                    }
                }
            }
        }
    }

    public static int getGoalFieldSlots() {
        return goalFieldSlots;
    }

    public static void setGoalFieldSlots(int slots) {
        goalFieldSlots = clampInt(slots, MIN_GOAL_FIELD_SLOTS, MAX_GOAL_FIELD_SLOTS);
    }

    public static boolean isAsyncPathfinding() {
        return asyncGoalFieldEnabled;
    }

    public static boolean isDistanceLod() {
        return distanceLodEnabled;
    }

    public static void setDistanceLod(boolean value) {
        distanceLodEnabled = value;
    }

    private static int applyDistanceLod(Level level, Mob mob, int budget) {
        try {
            var players = level.players();
            if (players.isEmpty()) return budget;
            double mx = mob.getX();
            double my = mob.getY();
            double mz = mob.getZ();
            double nearestSq = Double.MAX_VALUE;
            for (int i = 0; i < players.size(); i++) {
                var p = players.get(i);
                double dx = p.getX() - mx;
                double dy = p.getY() - my;
                double dz = p.getZ() - mz;
                double d = dx * dx + dy * dy + dz * dz;
                if (d < nearestSq) nearestSq = d;
            }
            if (nearestSq > 4096.0D) return Math.max(24, budget >>> 2);
            if (nearestSq > 1024.0D) return Math.max(32, budget >>> 1);
            return budget;
        } catch (IndexOutOfBoundsException | ConcurrentModificationException ignored) {
            return budget;
        }
    }

    public static void setAsyncPathfinding(boolean value) {
        asyncGoalFieldEnabled = value;
        if (value) {
            AsyncGoalFieldWorker.prewarm();
        } else {
            AsyncGoalFieldWorker.shutdown();
            synchronized (SLOTS) {
                for (Slot s : SLOTS) s.asyncCompleted.clear();
            }
        }
    }

    public static int getGoalFieldMaxNodes() {
        return goalFieldMaxNodes;
    }

    public static void setGoalFieldMaxNodes(int maxNodes) {
        goalFieldMaxNodes = clampInt(maxNodes, MIN_GOAL_FIELD_MAX_NODES, MAX_GOAL_FIELD_MAX_NODES);
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static void release() {
        POOL.remove();
        LAST_NANOS.remove();
        dropShared();
        AsyncGoalFieldWorker.shutdown();
    }

    public static synchronized void reset() {
        AsyncGoalFieldWorker.shutdown();
        POOL.remove();
        LAST_NANOS.remove();
        synchronized (SLOTS) {
            SLOTS.clear();
        }
        sharedRetired.set(0L);
        sharedRetiredInvalidations.set(0L);
        calls.reset();
        declined.reset();
        sharedCalls.reset();
        memoHits.reset();
        goalFieldBuilds.reset();
        goalFieldPartialBuilds.reset();
        goalFieldAsyncBuilds.reset();
        goalFieldAsyncFallbacks.reset();
        goalFieldAsyncErrors.reset();
        goalFieldHits.reset();
        sharedOverflows.reset();
        expandedTotal.reset();
        cellsTotal.reset();
        nanosTotal.reset();
        errors.reset();
        verified.reset();
        mismatches.reset();
        overflows.reset();
        partials.reset();
        compareRuns = compareMineNanos = compareVanillaNanos = compareBothReached = 0L;
        compareMineOnly = compareVanillaOnly = compareWorse = 0L;
        compareRatioSum = compareRatioMax = 0.0;
        enabled = readBoolean(PROPERTY, true);
    }

    public static String status() {
        long c = calls.sum();
        long d = declined.sum();
        long handled = Math.max(0L, c - d);
        return String.format(Locale.ROOT,
            "%s, weight=%.2f, smooth=%s, verify=%s, compare=%s; requests=%d, handled=%d, declined=%d (vanilla), "
                + "shared=%d, expanded/request=%.1f, cells classified/request=%.1f, "
                + "avg=%.3f ms, errors=%d",
            enabled ? "ON" : "OFF", weight, onOff(smooth), onOff(verify), onOff(compare),
            c, handled, d, sharedCalls.sum(),
            handled > 0 ? (double) expandedTotal.sum() / handled : 0.0, handled > 0 ? (double) cellsTotal.sum() / handled : 0.0,
            handled > 0 ? nanosTotal.sum() / 1.0E6 / handled : 0.0, errors.sum());
    }

    public static List<String> detailLines() {
        List<String> lines = new ArrayList<>();
        lines.add(cacheLine());
        long ver = verified.sum();
        long mis = mismatches.sum();
        if (ver > 0 || mis > 0) {
            lines.add(String.format(Locale.ROOT, "verify: %d paths walked through vanilla getNeighbors, %d mismatches%s",
                ver, mis, mis > 0 ? " (first ones are in the log)" : ""));
        }
        long ovf = overflows.sum();
        if (ovf > 0) {
            lines.add("floor classes: " + ovf + " requests left to vanilla (more than " + JpsTerrain.VARIANTS
                + " kinds of floor height for one path type nearby)");
        }
        long part = partials.sum();
        if (part > 0) {
            lines.add("fences and doors: " + part + " requests left to vanilla (a mob that paths through fences or closed doors, "
                + "or starts in one: vanilla's collision sweep from the mob's own position is not modelled)");
        }
        if (compareRuns > 0) {
            lines.add(String.format(Locale.ROOT,
                "compare: %d requests, engine %.3f ms vs vanilla %.3f ms per request (x%.2f faster); "
                    + "reached by both %d, only engine %d, only vanilla %d; "
                    + "path cost engine/vanilla avg %.3f, max %.3f, worse than +5%%: %d",
                compareRuns, compareMineNanos / 1.0E6 / compareRuns, compareVanillaNanos / 1.0E6 / compareRuns,
                compareMineNanos > 0 ? (double) compareVanillaNanos / compareMineNanos : 0.0,
                compareBothReached, compareMineOnly, compareVanillaOnly,
                compareBothReached > 0 ? compareRatioSum / compareBothReached : 0.0, compareRatioMax, compareWorse));
        }
        return lines;
    }

    private static String cacheLine() {
        int blocks = 0;
        int slotCount;
        long restarts = sharedRetired.get(), invalidations = sharedRetiredInvalidations.get();
        synchronized (SLOTS) {
            slotCount = SLOTS.size();
            for (Slot s : SLOTS) {
                blocks += s.search.blocks();
                restarts += s.search.resets;
                invalidations += s.search.invalidations;
            }
        }
        long sOvf = sharedOverflows.sum();
        return String.format(Locale.ROOT, "shared cell cache: %s, %d caches holding %d blocks (%d KB), %d requests served (%d exact memo hits, %d goal-field hits / %d builds [%d partial, %d async, %d sync-fallback]), "
                + "%d restarts, %d block/chunk changes met, restart after %d ticks at the latest%s",
            cache ? "ON" : "OFF", slotCount, blocks, blocks * 2L, sharedCalls.sum(), memoHits.sum(), goalFieldHits.sum(), goalFieldBuilds.sum(), goalFieldPartialBuilds.sum(), goalFieldAsyncBuilds.sum(), goalFieldAsyncFallbacks.sum(), restarts, invalidations, cacheTtl,
            sOvf > 0 ? ", " + sOvf + " times the floor kinds did not fit one class table (that kind searched without the cache for a while)" : "");
    }

    private static String onOff(boolean value) {
        return value ? "ON" : "OFF";
    }

    private static boolean readBoolean(String property, boolean fallback) {
        String value = System.getProperty(property);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    private static double readWeight() {
        try {
            double value = Double.parseDouble(System.getProperty(PROPERTY + ".weight", Double.toString(DEFAULT_WEIGHT)));
            return Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, value));
        } catch (NumberFormatException e) {
            return DEFAULT_WEIGHT;
        }
    }

    private static Set<String> readExcluded() {
        Set<String> ids = ConcurrentHashMap.newKeySet();
        String value = System.getProperty(PROPERTY + ".exclude", "");
        for (String id : value.split(",")) {
            String trimmed = id.trim();
            if (!trimmed.isEmpty()) ids.add(trimmed.contains(":") ? trimmed : "minecraft:" + trimmed);
        }
        return ids;
    }
}
