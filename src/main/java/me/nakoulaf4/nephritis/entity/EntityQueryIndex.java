package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.monitor.NephritisProfiler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

public final class EntityQueryIndex {
    private static final String CACHE_PROPERTY = "nephritis.entityquery.cache";
    private static final String CANDIDATE_PROPERTY = "nephritis.entityquery.candidates";
    private static final String ORACLE_PROPERTY = "nephritis.entityquery.oracle";
    private static final int ORACLE_MASK = 0xFF;

    private static final double COLLISION_EPSILON = 1.0E-6D;
    private static final Class<?> ADASTRA_MULTIPART = findOptionalClass("earth.terrarium.adastra.common.entities.multipart.MultipartEntity");

    private static volatile boolean enabled = readBoolean(CACHE_PROPERTY, true);
    private static volatile boolean candidatesEnabled = readBoolean(CANDIDATE_PROPERTY, false);
    private static final boolean oracleEnabled = readBoolean(ORACLE_PROPERTY, true);
    private static volatile boolean oracleTripped;
    private static volatile boolean disabledByOffThread;

    private static final Map<ServerLevel, WorldIndex> WORLDS = new IdentityHashMap<>();

    private static volatile boolean anyIndex;

    private static final AtomicLong queries = new AtomicLong();
    private static final AtomicLong candidateQueries = new AtomicLong();
    private static final AtomicLong emptyQueries = new AtomicLong();
    private static final AtomicLong emptyTypedSkips = new AtomicLong();
    private static final AtomicLong oracleChecks = new AtomicLong();
    private static final AtomicLong oracleMismatches = new AtomicLong();

    private static final ThreadLocal<Boolean> BYPASS = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<CollisionProbe> COLLISION_PROBE = ThreadLocal.withInitial(CollisionProbe::new);
    private static final ThreadLocal<TypedEmptyProbe> TYPED_EMPTY_PROBE = ThreadLocal.withInitial(TypedEmptyProbe::new);
    private static final ThreadLocal<ClassOtherProbe> CLASS_OTHER_PROBE = ThreadLocal.withInitial(ClassOtherProbe::new);

    private static final class TypedEmptyProbe implements Predicate<Entity> {
        EntityTypeTest<Entity, ?> typeTest;
        AABB queryBox;

        @Override
        public boolean test(Entity entity) {
            if (entity == null || entity.isRemoved() || !isInWorld(entity)) return false;
            if (!entity.getBoundingBox().intersects(queryBox)) return false;
            if (ADASTRA_MULTIPART != null && ADASTRA_MULTIPART.isInstance(entity)) return true;
            return typeTest.tryCast(entity) != null;
        }
    }

    private static final class ClassOtherProbe implements Predicate<Entity> {
        Entity self;
        Class<?> targetClass;
        double minX, minY, minZ, maxX, maxY, maxZ;

        @Override
        public boolean test(Entity entity) {
            if (entity == null || entity == self || entity.isRemoved() || !isInWorld(entity)) return false;
            if (!targetClass.isInstance(entity)) return false;
            AABB box = entity.getBoundingBox();
            return box.minX < maxX && box.maxX > minX
                && box.minY < maxY && box.maxY > minY
                && box.minZ < maxZ && box.maxZ > minZ;
        }
    }

    private static final class CollisionProbe implements Predicate<Entity> {
        Entity source;
        AABB queryBox;
        boolean error;

        @Override
        public boolean test(Entity entity) {
            if (entity == source || entity.isRemoved() || !isInWorld(entity)) return false;
            if (!entity.getBoundingBox().intersects(queryBox)) return false;
            try {

                return !entity.isSpectator() && source.canCollideWith(entity);
            } catch (Throwable ignored) {
                error = true;
                return true;
            }
        }
    }

    private EntityQueryIndex() {}

    public static boolean isEnabled() {
        return enabled && !disabledByOffThread && !NephritisMixinPlugin.shouldYieldEntityQuery();
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        synchronized (WORLDS) {
            WORLDS.clear();
            anyIndex = false;
        }
        if (!value) {

            candidatesEnabled = false;
        }
    }

    public static void resetOracle() {
        oracleTripped = false;
        candidatesEnabled = readBoolean(CANDIDATE_PROPERTY, false) && oracleEnabled;
        synchronized (WORLDS) {
            WORLDS.clear();
        }
    }

    public static boolean isCandidatesEnabled() {
        return candidatesEnabled;
    }

    public static void setCandidatesEnabled(boolean value) {
        if (value && !oracleEnabled) {
            Nephritis.LOGGER.warn("Entity candidate index requires the vanilla oracle; set -D{}=true and restart.", ORACLE_PROPERTY);
            candidatesEnabled = false;
            return;
        }
        candidatesEnabled = value && !oracleTripped;
    }

    public static boolean isBypass() {
        return BYPASS.get();
    }

    private static boolean isServerThread(ServerLevel level) {
        if (level == null) return false;
        MinecraftServer server = level.getServer();
        return server != null && server.isSameThread();
    }

    public static List<Entity> query(ServerLevel level, Entity except, AABB bounds,
                                     Predicate<? super Entity> predicate) {

        if (!isEnabled() || !candidatesEnabled || oracleTripped || bounds == null
            || !isServerThread(level) || hasPartEntities(level)) return null;
        long start = System.nanoTime();
        try {
            queries.incrementAndGet();
            WorldIndex index = world(level);
            List<Entity> candidates = index.candidates(bounds);
            if (candidates == null) return null;

            ArrayList<Entity> result = new ArrayList<>(candidates.size());
            for (Entity entity : candidates) {
                if (entity == except || entity.isRemoved() || !isInWorld(entity)) continue;
                if (!entity.getBoundingBox().intersects(bounds)) continue;
                if (ADASTRA_MULTIPART != null && ADASTRA_MULTIPART.isInstance(entity)) return null;
                if (predicate == null || predicate.test(entity)) result.add(entity);
            }
            candidateQueries.incrementAndGet();
            if (result.isEmpty()) emptyQueries.incrementAndGet();

            if (shouldSampleOracle()) {
                List<Entity> vanilla = vanillaRaw(level, except, bounds, predicate);
                oracleChecks.incrementAndGet();
                if (!sameMembership(result, vanilla)) {
                    tripOracle("raw entity query", level, bounds);
                    return vanilla;
                }
            }
            return result;
        } finally {
            NephritisProfiler.record(NephritisProfiler.Bucket.ENTITY_QUERY_INDEX, start);
        }
    }

    public static <T extends Entity> List<T> queryTyped(
        ServerLevel level,
        EntityTypeTest<Entity, T> typeTest,
        AABB bounds,
        Predicate<? super T> predicate
    ) {

        if (!isEnabled() || oracleTripped || typeTest == null || bounds == null
            || !isServerThread(level) || hasPartEntities(level)) return null;
        if (!candidatesEnabled) {
            WorldIndex index = NephritisMixinPlugin.isLithiumCompatActive()
                ? worldIfInitialized(level)
                : world(level);
            if (index == null) return null;
            TypedEmptyProbe probe = TYPED_EMPTY_PROBE.get();
            probe.typeTest = typeTest;
            probe.queryBox = bounds;
            try {
                if (index.anyMatch(bounds, probe) == 0) {
                    emptyTypedSkips.incrementAndGet();
                    emptyQueries.incrementAndGet();
                    return new ArrayList<>(0);
                }
            } finally {
                probe.typeTest = null;
                probe.queryBox = null;
            }
            return null;
        }
        long start = System.nanoTime();
        try {
            queries.incrementAndGet();
            WorldIndex index = world(level);
            List<Entity> candidates = index.candidates(bounds);
            if (candidates == null) return null;

            ArrayList<T> result = new ArrayList<>(candidates.size());
            for (Entity entity : candidates) {
                if (entity.isRemoved() || !isInWorld(entity)) continue;
                if (!entity.getBoundingBox().intersects(bounds)) continue;
                if (ADASTRA_MULTIPART != null && ADASTRA_MULTIPART.isInstance(entity)) return null;
                T cast = typeTest.tryCast(entity);
                if (cast == null) continue;
                if (predicate == null || predicate.test(cast)) result.add(cast);
            }
            candidateQueries.incrementAndGet();
            if (result.isEmpty()) emptyQueries.incrementAndGet();

            if (shouldSampleOracle()) {
                List<T> vanilla = vanillaTyped(level, typeTest, bounds, predicate);
                oracleChecks.incrementAndGet();
                if (!sameMembership(result, vanilla)) {
                    tripOracle("typed entity query", level, bounds);
                    return vanilla;
                }
            }
            return result;
        } finally {
            NephritisProfiler.record(NephritisProfiler.Bucket.ENTITY_QUERY_INDEX, start);
        }
    }

    public static boolean isProvablyEmptyForCollision(ServerLevel level, Entity source, AABB bounds) {
        if (!isEnabled() || source == null || bounds == null
            || !isServerThread(level) || hasPartEntities(level)) return false;

        WorldIndex index = (!candidatesEnabled && NephritisMixinPlugin.isLithiumCompatActive())
            ? worldIfInitialized(level)
            : world(level);
        if (index == null) return false;
        long start = System.nanoTime();
        try {
            AABB queryBox = bounds.inflate(COLLISION_EPSILON);
            CollisionProbe probe = COLLISION_PROBE.get();
            probe.source = source;
            probe.queryBox = queryBox;
            probe.error = false;
            try {
                int match = index.anyMatch(queryBox, probe);
                return match == 0 && !probe.error;
            } finally {
                probe.source = null;
                probe.queryBox = null;
            }
        } finally {
            NephritisProfiler.record(NephritisProfiler.Bucket.COLLIDER_QUERY, start);
        }
    }

    public static boolean isProvablyAloneOfClass(
        ServerLevel level,
        Entity self,
        Class<?> targetClass,
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ
    ) {
        if (!isEnabled() || oracleTripped || self == null || targetClass == null
            || !isServerThread(level) || hasPartEntities(level)) return false;
        WorldIndex index = (!candidatesEnabled && NephritisMixinPlugin.isLithiumCompatActive())
            ? worldIfInitialized(level)
            : world(level);
        if (index == null) return false;
        ClassOtherProbe probe = CLASS_OTHER_PROBE.get();
        probe.self = self;
        probe.targetClass = targetClass;
        probe.minX = minX;
        probe.minY = minY;
        probe.minZ = minZ;
        probe.maxX = maxX;
        probe.maxY = maxY;
        probe.maxZ = maxZ;
        try {
            return index.anyMatchCoords(minX, minY, minZ, maxX, maxY, maxZ, probe) == 0;
        } finally {
            probe.self = null;
            probe.targetClass = null;
        }
    }

    public static String status() {
        if (NephritisMixinPlugin.shouldYieldEntityQuery()) {
            return "YIELDED (" + NephritisMixinPlugin.detectedAsyncEntityMod() + ")";
        }
        if (disabledByOffThread) {
            return "OFF (off-thread entity mutation detected)";
        }
        return "cache=" + (enabled ? "ON" : "OFF")
            + " candidates=" + (candidatesEnabled ? "ON" : "OFF")
            + " oracle=" + (oracleEnabled ? "ON" : "OFF")
            + " tripped=" + (oracleTripped ? "YES" : "NO")
            + " queries=" + queries.get()
            + " candidate=" + candidateQueries.get()
            + " empty=" + emptyQueries.get()
            + " emptyTyped=" + emptyTypedSkips.get()
            + " oracleChecks=" + oracleChecks.get()
            + " mismatches=" + oracleMismatches.get();
    }

    public static void onEntityJoin(ServerLevel level, Entity entity) {
        if (level == null || entity == null) return;
        if (!isServerThread(level)) {
            tripOffThread();
            return;
        }
        WorldIndex index = worldIfInitialized(level);
        if (index != null) index.add(entity);
    }

    public static void onEntityLeave(ServerLevel level, Entity entity) {
        if (level == null || entity == null) return;
        if (!isServerThread(level)) {
            tripOffThread();
            return;
        }
        WorldIndex index = worldIfInitialized(level);
        if (index != null) index.remove(entity);
    }

    public static void onServerStopping() {
        disabledByOffThread = false;
        synchronized (WORLDS) {
            WORLDS.clear();
            anyIndex = false;
        }
    }

    private static void tripOffThread() {
        if (!anyIndex) return;
        disabledByOffThread = true;
        synchronized (WORLDS) {
            WORLDS.clear();
            anyIndex = false;
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        if (level == null) return;
        synchronized (WORLDS) {
            if (WORLDS.remove(level) != null && WORLDS.isEmpty()) {
                anyIndex = false;
            }
        }
    }

    public static void onEntityMoved(Entity entity) {
        if (!enabled || !anyIndex || entity == null || !isInWorld(entity) || entity.isRemoved()) return;
        if (entity.level().isClientSide() || !(entity.level() instanceof ServerLevel level)) return;
        if (!isServerThread(level)) {
            tripOffThread();
            return;
        }
        WorldIndex index = worldIfInitialized(level);
        if (index != null) index.update(entity);
    }

    private static boolean isInWorld(Entity entity) {
        //? if forge {
        return entity.isAddedToWorld();
        //? } else {
        /*return !entity.isRemoved();
        *///? }
    }

    private static Class<?> findOptionalClass(String name) {
        try {
            return Class.forName(name, false, EntityQueryIndex.class.getClassLoader());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean hasPartEntities(ServerLevel level) {
        //? if forge || (neoforge && <=1.21.1) {
        return !level.getPartEntities().isEmpty();
        //? } else {
        /*return !level.getDragons().isEmpty();
        *///? }
    }

    public static List<Entity> vanillaRaw(ServerLevel level, Entity except, AABB bounds,
                                          Predicate<? super Entity> predicate) {
        boolean previous = BYPASS.get();
        BYPASS.set(true);
        try {
            return level.getEntities(except, bounds, predicate);
        } finally {
            BYPASS.set(previous);
        }
    }

    public static <T extends Entity> List<T> vanillaTyped(ServerLevel level,
                                                           EntityTypeTest<Entity, T> typeTest,
                                                           AABB bounds,
                                                           Predicate<? super T> predicate) {
        boolean previous = BYPASS.get();
        BYPASS.set(true);
        try {
            return level.getEntities(typeTest, bounds, predicate);
        } finally {
            BYPASS.set(previous);
        }
    }

    private static WorldIndex world(ServerLevel level) {
        synchronized (WORLDS) {
            WorldIndex index = WORLDS.get(level);
            if (index == null) {
                index = new WorldIndex();
                for (Entity entity : level.getAllEntities()) index.add(entity);
                WORLDS.put(level, index);
                anyIndex = true;
            }
            return index;
        }
    }

    private static WorldIndex worldIfInitialized(ServerLevel level) {
        synchronized (WORLDS) {
            return WORLDS.get(level);
        }
    }

    private static boolean shouldSampleOracle() {
        return oracleEnabled && !oracleTripped && (queries.get() & ORACLE_MASK) == 0L;
    }

    private static void tripOracle(String kind, ServerLevel level, AABB bounds) {
        oracleMismatches.incrementAndGet();
        oracleTripped = true;
        candidatesEnabled = false;
        Nephritis.LOGGER.error(
            "[entity-query-oracle] {} mismatch in {} at {}. Candidate index disabled; vanilla retained.",
            //? if >=1.21.11 {
            /*kind, level.dimension().identifier(), bounds);
            *///? } else {
            kind, level.dimension().location(), bounds);
            //? }
    }

    private static boolean sameMembership(List<? extends Entity> a, List<? extends Entity> b) {
        if (a.size() != b.size()) return false;
        IdentityHashMap<Entity, Boolean> seen = new IdentityHashMap<>(Math.max(16, a.size() * 2));
        for (Entity entity : a) seen.put(entity, Boolean.TRUE);
        for (Entity entity : b) if (!seen.containsKey(entity)) return false;
        return true;
    }

    private static boolean readBoolean(String property, boolean fallback) {
        String value = System.getProperty(property);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    private static final class WorldIndex {

        private final AabbGrid<Entity> grid = new AabbGrid<>();

        private void add(Entity entity) {
            if (entity == null || entity.isRemoved()) return;
            AABB box = entity.getBoundingBox();
            grid.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
        }

        private void remove(Entity entity) {
            grid.remove(entity);
        }

        private void update(Entity entity) {
            if (entity == null || !isInWorld(entity) || entity.isRemoved()) return;
            AABB box = entity.getBoundingBox();
            grid.update(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
        }

        private List<Entity> candidates(AABB query) {
            long start = System.nanoTime();
            try {
                ArrayList<Entity> result = new ArrayList<>();
                if (!grid.collect(query.minX, query.minY, query.minZ, query.maxX, query.maxY, query.maxZ, result)) {
                    return null;
                }
                return result;
            } finally {
                NephritisProfiler.record(NephritisProfiler.Bucket.ENTITY_QUERY, start);
            }
        }

        private int anyMatch(AABB query, Predicate<Entity> matcher) {
            long start = System.nanoTime();
            try {
                return grid.anyMatch(query.minX, query.minY, query.minZ, query.maxX, query.maxY, query.maxZ, matcher);
            } finally {
                NephritisProfiler.record(NephritisProfiler.Bucket.ENTITY_QUERY, start);
            }
        }

        private int anyMatchCoords(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                   Predicate<Entity> matcher) {
            return grid.anyMatch(minX, minY, minZ, maxX, maxY, maxZ, matcher);
        }
    }
}
