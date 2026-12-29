package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
//? if >=1.21.11 {
/*import net.minecraft.world.level.gamerules.GameRules;
*///? } else {
import net.minecraft.world.level.GameRules;
//? }
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public final class CrammingDispatcher {
    private static volatile boolean enabled = true;
    private static volatile boolean preferNative = true;
    private static volatile String deferredTo;

    private static final int INITIAL_CAPACITY = 2048;
    private static final int MAX_ENTITIES = 65536;
    private static final int BRUTE_FORCE_THRESHOLD = 16;
    private static final double MIN_CONTACT = 0.01D;
    private static final double PUSH_SCALE = 0.05D;

    private static final double VANILLA_PAIR_FACTOR = 2.0D;
    private static final double MIN_CELL_SIZE = 2.0D;
    private static final int IN_STRIDE = 8;
    private static final int OUT_STRIDE = 4;

    private static final List<Mob> MOBS = new ArrayList<>(INITIAL_CAPACITY);
    private static final Long2ObjectOpenHashMap<IntArrayList> CELLS = new Long2ObjectOpenHashMap<>();
    private static final ArrayList<Input> INPUTS = new ArrayList<>(INITIAL_CAPACITY);
    private static double[] accumDx = new double[INITIAL_CAPACITY];
    private static double[] accumDz = new double[INITIAL_CAPACITY];
    private static int[] crowded = new int[INITIAL_CAPACITY];
    private static double[] nativeRequest = new double[INITIAL_CAPACITY * IN_STRIDE];
    private static double[] nativeResult = new double[INITIAL_CAPACITY * OUT_STRIDE];

    private static final ConcurrentHashMap<ServerLevel, TickState> TICK_STATES = new ConcurrentHashMap<>();
    private static final IdentityHashMap<ServerLevel, WorldMobs> TRACKED_MOBS = new IdentityHashMap<>();

    private static long diagBatches;
    private static long diagMobs;
    private static long diagPushed;
    private static long diagDamaged;
    private static long diagNative;
    private static long diagJava;
    private static long diagLastLogNs = System.nanoTime();
    private static long diagLastMaxWarnNs = System.nanoTime();

    private CrammingDispatcher() {}

    public static boolean isEnabled() { return enabled; }

    public static void setEnabled(boolean value) {
        if (value) {
            deferredTo = null;
        }
        enabled = value;
        Nephritis.LOGGER.debug("Nephritis cramming {}", value ? "enabled" : "disabled");
    }

    public static void deferTo(String modId) {
        deferredTo = modId;
        enabled = false;
        Nephritis.LOGGER.debug("Nephritis detected cramming mod ({}): deferring entity cramming to avoid duplicate work.", modId);
    }

    public static boolean isNativePreferred() { return preferNative; }

    public static void setNativePreferred(boolean value) {
        preferNative = value;
        Nephritis.LOGGER.debug("Nephritis cramming native backend preference: {}", value ? NativeBridge.backendName() : "JAVA");
    }

    public static String backendStatus() {
        String base = preferNative && NativeBridge.isAvailable() ? NativeBridge.backendName() : "JAVA";
        String def = deferredTo;
        return (!enabled && def != null) ? base + " (deferred to " + def + ")" : base;
    }

    public static void preTickServer(MinecraftServer server) {
        if (!enabled || server == null || !server.isSameThread()) {
            return;
        }
        final int tick = server.getTickCount();
        for (ServerLevel world : server.getAllLevels()) {
            if (world == null) continue;
            //? if >=1.21.1 {
            /*if (!world.tickRateManager().runsNormally()) continue;
            *///? }
            TickState state = tickState(world);
            if (tick == state.lastTick || tick == state.fallbackTick) continue;
            state.lastTick = tick;
            if (!runBatch(world)) {
                state.fallbackTick = tick;
            }
        }
        logDiagnosticsIfDue();
    }

    public static boolean handle(Mob caller) {
        if (!enabled || caller.level().isClientSide() || !(caller.level() instanceof ServerLevel world)) {
            return false;
        }
        MinecraftServer server = world.getServer();
        if (server == null) {
            return false;
        }
        final int tick = server.getTickCount();
        TickState state = tickState(world);
        if (tick == state.fallbackTick) {
            return false;
        }
        if (tick == state.lastTick) {
            return true;
        }
        if (!server.isSameThread()) {
            return false;
        }
        state.lastTick = tick;
        if (!runBatch(world)) {
            state.fallbackTick = tick;
            return false;
        }
        logDiagnosticsIfDue();
        return true;
    }

    private static boolean runBatch(ServerLevel world) {
        final long profileStart = System.nanoTime();
        try {
            MOBS.clear();
            synchronized (TRACKED_MOBS) {
                WorldMobs tracked = trackedMobs(world);
                ArrayList<Mob> pool = tracked.list;
                for (int i = pool.size() - 1; i >= 0; i--) {
                    Mob mob = pool.get(i);
                    if (mob == null || mob.isRemoved() || mob.level() != world) {
                        tracked.removeAt(i);
                        continue;
                    }
                    if (mob.isAlive()) {
                        MOBS.add(mob);
                    }
                }
            }
            final int count = MOBS.size();
            if (count == 0) return true;
            if (count > MAX_ENTITIES) {
                long now = System.nanoTime();
                if (now - diagLastMaxWarnNs >= 30_000_000_000L) {
                    diagLastMaxWarnNs = now;
                    Nephritis.LOGGER.warn("[cramming-dispatch] {} mobs exceeds MAX_ENTITIES={}, falling back to vanilla",
                        count, MAX_ENTITIES);
                }
                return false;
            }

            ensureCapacity(count);

            boolean nativeRan = false;
            if (preferNative && NativeBridge.isAvailable()) {
                try {
                    buildNativeInputDirect(count);
                    NativeBridge.compute(nativeRequest, nativeResult, count);
                    validateNativeResults(count);
                    readNativeResults(count);
                    diagNative++;
                    nativeRan = true;
                } catch (Throwable t) {
                    NativeBridge.disable("native cramming call failed; disabling it for this process", t);
                }
            }

            if (!nativeRan) {
                java.util.Arrays.fill(accumDx, 0, count, 0.0D);
                java.util.Arrays.fill(accumDz, 0, count, 0.0D);
                java.util.Arrays.fill(crowded, 0, count, 0);
                buildJavaInputs(count);
                if (count < BRUTE_FORCE_THRESHOLD) {
                    bruteForce(count);
                } else {
                    final double cellSize = computeCellSize(count);
                    buildCells(count, cellSize);
                    for (int i = 0; i < count; i++) {
                        Input a = INPUTS.get(i);
                        if (a.noPhysics) continue;
                        int cx = cellX(a.x, cellSize);
                        int cz = cellX(a.z, cellSize);
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                IntArrayList bucket = CELLS.get(cellKey(cx + dx, cz + dz));
                                if (bucket == null) continue;
                                for (int k = 0; k < bucket.size(); k++) {
                                    int j = bucket.getInt(k);
                                    if (j <= i) continue;
                                    processPair(i, j);
                                }
                            }
                        }
                    }
                }
                diagJava++;
            }

        //? if >=1.21.11 {
        /*final int maxCramming = world.getGameRules().get(GameRules.MAX_ENTITY_CRAMMING);
        *///? } else {
        final int maxCramming = world.getGameRules().getInt(GameRules.RULE_MAX_ENTITY_CRAMMING);
        //? }
        int pushed = 0;
        int damaged = 0;
        final boolean pacePush = me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin.network().pacePushedMobs();
        for (int i = 0; i < count; i++) {
            Mob mob = MOBS.get(i);
            double dx = accumDx[i];
            double dz = accumDz[i];
            if (dx != 0.0D || dz != 0.0D) {
                boolean pace = pacePush && me.nakoulaf4.nephritis.network.MobTrafficControl.shouldPaceMobPush(mob);
                //? if >=1.21.11 {
                /*boolean saved = pace && mob.needsSync;
                mob.push(dx, 0.0D, dz);
                if (pace) mob.needsSync = saved;
                *///? } else {
                boolean saved = pace && mob.hasImpulse;
                mob.push(dx, 0.0D, dz);
                if (pace) mob.hasImpulse = saved;
                //? }
                pushed++;
            }
            if (maxCramming > 0 && crowded[i] > maxCramming - 1 && mob.getRandom().nextInt(4) == 0) {
                //? if >=1.21.4 {
                /*mob.hurtServer(world, world.damageSources().cramming(), 6.0F);
                *///? } else {
                mob.hurt(world.damageSources().cramming(), 6.0F);
                //? }
                damaged++;
            }
        }

        diagBatches++;
        diagMobs += count;
        diagPushed += pushed;
            diagDamaged += damaged;
            return true;
        } finally {
            me.nakoulaf4.nephritis.monitor.NephritisProfiler.record(
                me.nakoulaf4.nephritis.monitor.NephritisProfiler.Bucket.CRAMMING, profileStart);
        }
    }

    private static void ensureCapacity(int count) {
        int cap = accumDx.length;
        if (count <= cap) return;
        int next = cap;
        while (next < count && next < MAX_ENTITIES) {
            next = Math.min(MAX_ENTITIES, next << 1);
        }
        accumDx = new double[next];
        accumDz = new double[next];
        crowded = new int[next];
        nativeRequest = new double[next * IN_STRIDE];
        nativeResult = new double[next * OUT_STRIDE];
    }

    private static void buildNativeInputDirect(int count) {
        final double[] req = nativeRequest;
        for (int i = 0; i < count; i++) {
            Mob mob = MOBS.get(i);
            AABB box = mob.getBoundingBox();
            int flags = 0;
            if (mob.isPushable()) flags |= 1;
            if (mob.isVehicle()) flags |= 1 << 1;
            boolean passenger = mob.isPassenger();
            if (passenger) flags |= 1 << 2;
            if (mob.noPhysics) flags |= 1 << 3;
            int id = mob.getId();
            int rootId = passenger && mob.getRootVehicle() != null ? mob.getRootVehicle().getId() : id;
            int b = i * IN_STRIDE;
            req[b] = id;
            req[b + 1] = flags;
            req[b + 2] = mob.getX();
            req[b + 3] = mob.getZ();
            req[b + 4] = (box.maxX - box.minX) * 0.5D;
            req[b + 5] = box.minY;
            req[b + 6] = box.maxY;
            req[b + 7] = rootId;
        }
    }

    private static void buildJavaInputs(int count) {
        INPUTS.clear();
        for (int i = 0; i < count; i++) {
            Mob mob = MOBS.get(i);
            AABB box = mob.getBoundingBox();
            boolean passenger = mob.isPassenger();
            int rootId = passenger && mob.getRootVehicle() != null ? mob.getRootVehicle().getId() : mob.getId();
            INPUTS.add(new Input(
                mob.getId(),
                mob.isPushable(),
                mob.isVehicle(),
                passenger,
                mob.noPhysics,
                mob.getX(), mob.getZ(),
                (box.maxX - box.minX) * 0.5D,
                box.minY, box.maxY,
                rootId
            ));
        }
    }

    private static void validateNativeResults(int count) {
        final double[] res = nativeResult;
        for (int i = 0; i < count * OUT_STRIDE; i++) {
            if (!Double.isFinite(res[i])) {
                throw new IllegalStateException("Native cramming returned a non-finite value at index " + i);
            }
        }
        final double maxImpulse = Math.max(128.0D, count * 0.1D);
        for (int i = 0; i < count; i++) {
            double dx = res[i * OUT_STRIDE + 1];
            double dz = res[i * OUT_STRIDE + 2];
            double c = res[i * OUT_STRIDE + 3];
            if (Math.abs(dx) > maxImpulse || Math.abs(dz) > maxImpulse
                || c < 0.0D || c > count) {
                throw new IllegalStateException("Native cramming returned implausible output for entity index " + i);
            }
        }
    }

    private static void readNativeResults(int count) {
        final double[] res = nativeResult;
        final double[] outDx = accumDx;
        final double[] outDz = accumDz;
        final int[] outCrowded = crowded;
        for (int i = 0; i < count; i++) {
            int b = i * OUT_STRIDE;
            outDx[i] = res[b + 1] * VANILLA_PAIR_FACTOR;
            outDz[i] = res[b + 2] * VANILLA_PAIR_FACTOR;
            outCrowded[i] = (int) res[b + 3];
        }
    }

    private static double computeCellSize(int count) {
        double maxHalf = 0.0D;
        for (int i = 0; i < count; i++) maxHalf = Math.max(maxHalf, INPUTS.get(i).halfWidth);
        return Math.max(MIN_CELL_SIZE, 2.0D * maxHalf);
    }

    private static void bruteForce(int count) {
        for (int i = 0; i < count; i++) {
            if (INPUTS.get(i).noPhysics) continue;
            for (int j = i + 1; j < count; j++) processPair(i, j);
        }
    }

    private static void buildCells(int count, double cellSize) {
        CELLS.clear();
        for (int i = 0; i < count; i++) {
            Input input = INPUTS.get(i);
            long key = cellKey(cellX(input.x, cellSize), cellX(input.z, cellSize));
            IntArrayList bucket = CELLS.get(key);
            if (bucket == null) {
                bucket = new IntArrayList();
                CELLS.put(key, bucket);
            }
            bucket.add(i);
        }
    }

    private static void processPair(int i, int j) {
        Input a = INPUTS.get(i);
        Input b = INPUTS.get(j);
        if (b.noPhysics || a.rootVehicleId == b.rootVehicleId) return;

        final double dx = b.x - a.x;
        final double dz = b.z - a.z;
        final double halfSum = a.halfWidth + b.halfWidth;
        if (Math.abs(dx) >= halfSum || Math.abs(dz) >= halfSum) return;
        if (!(a.minY < b.maxY && b.minY < a.maxY)) return;

        if (b.pushable && !b.passenger) crowded[i]++;
        if (a.pushable && !a.passenger) crowded[j]++;

        final double f = Math.max(Math.abs(dx), Math.abs(dz));
        if (f < MIN_CONTACT) return;
        final double sqrtF = Math.sqrt(f);
        final double dn = dx / sqrtF;
        final double en = dz / sqrtF;
        final double g = Math.min(1.0D, 1.0D / sqrtF);
        final double pushDx = dn * g * PUSH_SCALE * VANILLA_PAIR_FACTOR;
        final double pushDz = en * g * PUSH_SCALE * VANILLA_PAIR_FACTOR;

        if (a.pushable && !a.vehicle) {
            accumDx[i] -= pushDx;
            accumDz[i] -= pushDz;
        }
        if (b.pushable && !b.vehicle) {
            accumDx[j] += pushDx;
            accumDz[j] += pushDz;
        }
    }

    public static void onEntityJoin(ServerLevel level, Entity entity) {
        if (level == null || !(entity instanceof Mob mob)) return;
        synchronized (TRACKED_MOBS) {
            WorldMobs tracked = TRACKED_MOBS.get(level);
            if (tracked != null) tracked.add(mob);
        }
    }

    public static void onEntityLeave(ServerLevel level, Entity entity) {
        if (level == null || !(entity instanceof Mob mob)) return;
        synchronized (TRACKED_MOBS) {
            WorldMobs tracked = TRACKED_MOBS.get(level);
            if (tracked != null) tracked.remove(mob);
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        if (level == null) return;
        TICK_STATES.remove(level);
        synchronized (TRACKED_MOBS) {
            TRACKED_MOBS.remove(level);
        }
    }

    public static void onServerStopping() {
        TICK_STATES.clear();
        synchronized (TRACKED_MOBS) {
            TRACKED_MOBS.clear();
        }
        MOBS.clear();
        INPUTS.clear();
        CELLS.clear();
        if (accumDx.length > INITIAL_CAPACITY) {
            accumDx = new double[INITIAL_CAPACITY];
            accumDz = new double[INITIAL_CAPACITY];
            crowded = new int[INITIAL_CAPACITY];
            nativeRequest = new double[INITIAL_CAPACITY * IN_STRIDE];
            nativeResult = new double[INITIAL_CAPACITY * OUT_STRIDE];
        }
    }

    private static TickState tickState(ServerLevel world) {
        TickState state = TICK_STATES.get(world);
        if (state == null) {
            state = TICK_STATES.computeIfAbsent(world, k -> new TickState());
        }
        return state;
    }

    private static final class TickState {
        volatile int lastTick = Integer.MIN_VALUE;
        volatile int fallbackTick = Integer.MIN_VALUE;
    }

    private static WorldMobs trackedMobs(ServerLevel world) {
        WorldMobs tracked = TRACKED_MOBS.get(world);
        if (tracked == null) {
            tracked = new WorldMobs();
            for (Entity entity : world.getAllEntities()) {
                if (entity instanceof Mob mob && !mob.isRemoved()) {
                    tracked.add(mob);
                }
            }
            TRACKED_MOBS.put(world, tracked);
        }
        return tracked;
    }

    private static final class WorldMobs {
        final ArrayList<Mob> list = new ArrayList<>(128);
        private final Reference2IntOpenHashMap<Mob> index = new Reference2IntOpenHashMap<>(128);

        WorldMobs() {
            index.defaultReturnValue(-1);
        }

        void add(Mob mob) {
            if (mob == null || mob.isRemoved() || index.containsKey(mob)) return;
            index.put(mob, list.size());
            list.add(mob);
        }

        void remove(Mob mob) {
            int pos = index.removeInt(mob);
            if (pos >= 0) {
                removeSwap(pos);
            }
        }

        void removeAt(int pos) {
            Mob mob = list.get(pos);
            index.removeInt(mob);
            removeSwap(pos);
        }

        private void removeSwap(int pos) {
            int lastIdx = list.size() - 1;
            Mob last = list.remove(lastIdx);
            if (pos < lastIdx) {
                list.set(pos, last);
                index.put(last, pos);
            }
        }
    }

    private static int cellX(double value, double cellSize) { return (int) Math.floor(value / cellSize); }

    private static long cellKey(int x, int z) {
        long k = ((long) z & 0xffffffffL) << 32 | ((long) x & 0xffffffffL);
        k ^= 0xFE221E5EED1A0DBEL;
        k *= 0xBF58476D1CE4E5B9L;
        k ^= k >>> 27;
        k *= 0x94D049BB133111EBL;
        k ^= k >>> 31;
        return k;
    }

    private static void logDiagnosticsIfDue() {
        if (!Nephritis.LOGGER.isDebugEnabled()) return;
        long now = System.nanoTime();
        if (now - diagLastLogNs < 5_000_000_000L) return;
        diagLastLogNs = now;
        Nephritis.LOGGER.debug(
            "[cramming-dispatch] batches={} mobs={} pushed={} damaged={} native={} java={}",
            diagBatches, diagMobs, diagPushed, diagDamaged, diagNative, diagJava);
        diagBatches = diagMobs = diagPushed = diagDamaged = diagNative = diagJava = 0L;
    }

    private record Input(
        int id, boolean pushable, boolean vehicle, boolean passenger, boolean noPhysics,
        double x, double z, double halfWidth, double minY, double maxY, int rootVehicleId) {}
}
