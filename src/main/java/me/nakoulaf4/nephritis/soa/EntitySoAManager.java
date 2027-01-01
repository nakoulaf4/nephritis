package me.nakoulaf4.nephritis.soa;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.compat.ForeignMixinGuard;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Global coordinator for per-ServerLevel Zero-Copy SoA entity stores.
 */
public final class EntitySoAManager {
    private static volatile boolean enabled = readBoolean("nephritis.soa.enabled", true);
    private static volatile boolean phase1Cramming = readBoolean("nephritis.soa.cramming", true);
    private static volatile boolean phase2Query = readBoolean("nephritis.soa.query", true);
    private static volatile boolean phase3NearestPlayer = readBoolean("nephritis.soa.nearestPlayer", true);
    private static volatile boolean phase4AdaptiveSleep = readBoolean("nephritis.soa.sleep", true);
    private static volatile boolean sleepWhenNoPlayers = readBoolean("nephritis.soa.sleepNoPlayers", true);
    private static volatile int breakEvenThreshold = Math.max(0, Integer.getInteger("nephritis.soa.threshold", 128));
    private static volatile boolean verifyMode = readBoolean("nephritis.soa.verify", false);
    private static volatile int verifyInterval = Math.max(1, Integer.getInteger("nephritis.soa.verifyInterval", 20));
    private static volatile String deferredReason;

    private static final Map<ServerLevel, EntitySoAStore> STORES = new IdentityHashMap<>();
    private static volatile int sleepingStoreCount;

    static synchronized void adjustSleepingStores(int delta) {
        sleepingStoreCount = Math.max(0, sleepingStoreCount + delta);
    }

    private EntitySoAManager() {}

    public static boolean isEnabled() { return enabled; }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (value) deferredReason = null;
    }

    public static void defer(String reason) {
        deferredReason = reason;
        enabled = false;
        Nephritis.LOGGER.debug("Nephritis SoA deferred: {}", reason);
    }

    public static boolean isPhase1Cramming() { return enabled && phase1Cramming; }
    public static void setPhase1Cramming(boolean value) { phase1Cramming = value; }

    public static boolean isPhase2Query() { return enabled && phase2Query; }
    public static void setPhase2Query(boolean value) { phase2Query = value; }

    public static boolean isPhase3NearestPlayer() { return enabled && phase3NearestPlayer; }
    public static void setPhase3NearestPlayer(boolean value) { phase3NearestPlayer = value; }

    public static boolean isPhase4AdaptiveSleep() { return enabled && phase4AdaptiveSleep; }
    public static void setPhase4AdaptiveSleep(boolean value) { phase4AdaptiveSleep = value; }

    public static boolean isSleepWhenNoPlayers() { return sleepWhenNoPlayers; }
    public static void setSleepWhenNoPlayers(boolean value) { sleepWhenNoPlayers = value; }

    public static int breakEvenThreshold() { return breakEvenThreshold; }
    public static void setBreakEvenThreshold(int threshold) { breakEvenThreshold = Math.max(0, threshold); }

    public static boolean isVerifyMode() { return verifyMode; }
    public static void setVerifyMode(boolean value) { verifyMode = value; }
    public static int verifyInterval() { return verifyInterval; }

    public static void initCompat() {
        if (NephritisMixinPlugin.isAsyncEntityModActive()) {
            defer("async-entity mod active (" + NephritisMixinPlugin.detectedAsyncEntityMod() + ")");
            return;
        }
        String cramMod = NephritisMixinPlugin.detectedCrammingMod();
        if (cramMod != null) {
            phase1Cramming = false;
            Nephritis.LOGGER.debug("Nephritis SoA Phase 1 cramming deferred to {}", cramMod);
        }
        String foreignPush = ForeignMixinGuard.pushEntitiesForeignMod();
        if (foreignPush != null) {
            phase1Cramming = false;
            Nephritis.LOGGER.debug("Nephritis SoA Phase 1 cramming deferred to foreign mixin {}", foreignPush);
        }
        String sublevelMod = NephritisMixinPlugin.detectedSublevelPhysicsMod();
        if (sublevelMod != null) {
            phase2Query = false;
            Nephritis.LOGGER.debug("Nephritis SoA Phase 2 entity queries deferred to sub-level physics mod {}", sublevelMod);
        }
    }

    private static EntitySoAStore storeOf(ServerLevel level, boolean create) {
        if (level == null) return null;
        EntitySoAStore s = ((ServerLevelSoAAccess) level).nephritis$getSoaStore();
        if (s != null || !create) return s;
        return createStore(level);
    }

    private static EntitySoAStore createStore(ServerLevel level) {
        synchronized (STORES) {
            EntitySoAStore s = STORES.get(level);
            if (s == null) {
                s = new EntitySoAStore(level);
                STORES.put(level, s);
                ((ServerLevelSoAAccess) level).nephritis$setSoaStore(s);
            }
            return s;
        }
    }

    public static void onEntityJoin(ServerLevel level, Entity entity) {
        if (!enabled || level == null || entity == null) return;
        EntitySoAStore store = storeOf(level, true);
        if (store != null) store.add(entity);
    }

    public static void onEntityLeave(ServerLevel level, Entity entity) {
        if (level == null || entity == null) return;
        EntitySoAStore store = storeOf(level, false);
        if (store != null) store.remove(entity);
    }

    public static void onLevelUnload(ServerLevel level) {
        if (level == null) return;
        ((ServerLevelSoAAccess) level).nephritis$setSoaStore(null);
        EntitySoAStore removed;
        synchronized (STORES) {
            removed = STORES.remove(level);
        }
        if (removed != null) removed.clear();
    }

    public static void onServerStopping() {
        List<EntitySoAStore> all;
        synchronized (STORES) {
            for (ServerLevel lvl : STORES.keySet()) {
                ((ServerLevelSoAAccess) lvl).nephritis$setSoaStore(null);
            }
            all = new ArrayList<>(STORES.values());
            STORES.clear();
        }
        for (EntitySoAStore s : all) s.clear();
    }

    public static void preTick(ServerLevel level) {
        if (!enabled || level == null) return;
        MinecraftServer server = level.getServer();
        if (server == null || !server.isSameThread()) return;
        EntitySoAStore store = storeOf(level, false);
        if (store == null) return;
        store.preTick(server.getTickCount());
    }

    public static void postTick(ServerLevel level) {
        if (level == null) return;
        EntitySoAStore store = storeOf(level, false);
        if (store != null) store.postTick();
    }

    public static boolean handlePushEntities(Mob mob) {
        if (!enabled || !phase1Cramming || mob == null) return false;
        EntitySoAAccess acc = (EntitySoAAccess) mob;
        EntitySoAStore store = acc.nephritis$soaStore();
        return store != null && store.handlePushEntities(mob);
    }

    public static List<VoxelShape> collectEntityCollisions(ServerLevel level, Entity source, AABB bounds) {
        if (!enabled || !phase2Query || level == null) return null;
        EntitySoAStore store = storeOf(level, false);
        if (store == null || !store.isBatchActive()) return null;
        return store.collectEntityCollisions(source, bounds);
    }

    public static List<Entity> queryRaw(ServerLevel level, Entity except, AABB bounds, Predicate<? super Entity> predicate) {
        if (!enabled || !phase2Query || level == null) return null;
        EntitySoAStore store = storeOf(level, false);
        if (store == null || !store.isBatchActive()) return null;
        return store.queryRaw(except, bounds, predicate);
    }

    public static <T extends Entity> List<T> queryTyped(
        ServerLevel level, EntityTypeTest<Entity, T> typeTest, AABB bounds, Predicate<? super T> predicate
    ) {
        if (!enabled || !phase2Query || level == null) return null;
        EntitySoAStore store = storeOf(level, false);
        if (store == null || !store.isBatchActive()) return null;
        return store.queryTyped(typeTest, bounds, predicate);
    }

    public static boolean isStoreBatchActive(ServerLevel level) {
        if (!enabled || level == null) return false;
        EntitySoAStore store = storeOf(level, false);
        return store != null && store.isBatchActive();
    }

    public static ServerPlayer nearestPlayer(Level level, Entity entity, double maxDistance) {
        if (!enabled || !phase3NearestPlayer || !(level instanceof ServerLevel) || entity == null) return null;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        EntitySoAStore store = acc.nephritis$soaStore();
        return store != null ? store.nearestPlayer(entity, maxDistance) : null;
    }

    public static boolean hasZeroPlayers(Level level, Entity entity) {
        if (!enabled || !phase3NearestPlayer || !(level instanceof ServerLevel) || entity == null) return false;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        EntitySoAStore store = acc.nephritis$soaStore();
        return store != null && store.hasZeroPlayers();
    }

    public static float nearestPlayerDistSq(Entity entity) {
        if (!enabled || !phase3NearestPlayer || entity == null) return -1.0f;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        EntitySoAStore store = acc.nephritis$soaStore();
        return store != null ? store.nearestPlayerDistSq(entity) : -1.0f;
    }

    public static boolean shouldSoftSleep(Mob mob) {
        if (sleepingStoreCount == 0 || !enabled || !phase4AdaptiveSleep || mob == null) return false;
        EntitySoAAccess acc = (EntitySoAAccess) mob;
        EntitySoAStore store = acc.nephritis$soaStore();
        return store != null && store.shouldSoftSleep(mob);
    }

    public static String status() {
        String state = enabled ? "ON" : (deferredReason != null ? "OFF (" + deferredReason + ")" : "OFF");
        String backend = NativeBridge.isSoaAvailable() ? "RUST-ZERO-COPY-SIMD" : "JAVA-FALLBACK";
        int totalEnt = 0, t0 = 0, t1 = 0, t2 = 0;
        long batches = 0, nanos = 0, queries = 0, pushed = 0, sleep = 0, vChecks = 0, vMis = 0;
        synchronized (STORES) {
            for (EntitySoAStore s : STORES.values()) {
                totalEnt += s.count();
                t0 += s.tier0Count();
                t1 += s.tier1Count();
                t2 += s.tier2Count();
                batches += s.totalBatches();
                nanos += s.totalBatchNanos();
                queries += s.totalQueries();
                pushed += s.totalPushed();
                sleep += s.totalSleepSkips();
                vChecks += s.totalVerifyChecks();
                vMis += s.totalVerifyMismatches();
            }
        }
        double avgUs = batches == 0 ? 0.0D : (nanos / 1000.0D) / batches;
        return String.format(
            Locale.ROOT,
            "%s [%s, threshold=%d, P1=%s P2=%s P3=%s P4=%s, verify=%s] entities=%d (T0=%d T1=%d T2=%d) classes(T0=%d T1=%d T2=%d) cbDowngrades=%d batches=%d (avg=%.1fus) pushed=%d queries=%d sleepSkips=%d verifyErr=%d/%d",
            state, backend, breakEvenThreshold,
            phase1Cramming ? "ON" : "OFF",
            phase2Query ? "ON" : "OFF",
            phase3NearestPlayer ? "ON" : "OFF",
            phase4AdaptiveSleep ? "ON" : "OFF",
            verifyMode ? "ON" : "OFF",
            totalEnt, t0, t1, t2,
            EntityCapabilities.tier0ClassCount(),
            EntityCapabilities.tier1ClassCount(),
            EntityCapabilities.tier2ClassCount(),
            EntityCapabilities.circuitBreakerDowngrades(),
            batches, avgUs, pushed, queries, sleep, vMis, vChecks
        );
    }

    public static List<String> detailLines() {
        List<String> lines = new ArrayList<>();
        lines.add("Nephritis SoA: " + status());
        synchronized (STORES) {
            for (Map.Entry<ServerLevel, EntitySoAStore> e : STORES.entrySet()) {
                lines.add("  [" + EntitySoAAdapter.dimensionId(e.getKey()) + "] " + e.getValue().summary());
            }
        }
        return lines;
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
