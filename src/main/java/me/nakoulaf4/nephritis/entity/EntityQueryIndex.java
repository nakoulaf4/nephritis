package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.mixin.ServerLevelDragonPartsAccessor;
import me.nakoulaf4.nephritis.monitor.NephritisProfiler;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.player.Player;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
*///? } elif >=1.21.4 {
/*import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.vehicle.AbstractBoat;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
*///? } else {
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
//? }
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public final class EntityQueryIndex {
    private static final String CACHE_PROPERTY = "nephritis.entityquery.cache";
    private static final String CANDIDATE_PROPERTY = "nephritis.entityquery.candidates";
    private static final String ORACLE_PROPERTY = "nephritis.entityquery.oracle";
    private static final int ORACLE_MASK = 0xFF;

    private static final double COLLISION_EPSILON = 1.0E-6D;
    private static final Class<?> ADASTRA_MULTIPART = findOptionalClass("earth.terrarium.adastra.common.entities.multipart.MultipartEntity");

    private static final ClassValue<Boolean> IS_VANILLA_ENTITY = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    //? if >=1.21.4 {
    /*private static final Class<?> BOAT_BASE_CLASS = AbstractBoat.class;
    *///? } else {
    private static final Class<?> BOAT_BASE_CLASS = Boat.class;
    //? }

    //? if >=1.21.8 {
    /*private static final Class<?>[] CAN_BE_COLLIDED_PARAMS = new Class<?>[] { Entity.class };
    *///? } else {
    private static final Class<?>[] CAN_BE_COLLIDED_PARAMS = new Class<?>[0];
    //? }
    private static final Class<?>[] CAN_COLLIDE_PARAMS = new Class<?>[] { Entity.class };

    private static final String CAN_BE_COLLIDED_WITH_NAME = resolveUniqueSharedBooleanMethod(
        Entity.class, Shulker.class, BOAT_BASE_CLASS, CAN_BE_COLLIDED_PARAMS
    );
    private static final String CAN_COLLIDE_WITH_NAME = resolveUniqueSharedBooleanMethod(
        Entity.class, AbstractMinecart.class, BOAT_BASE_CLASS, CAN_COLLIDE_PARAMS
    );

    private static final ClassValue<Boolean> OVERRIDES_CAN_BE_COLLIDED_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (CAN_BE_COLLIDED_WITH_NAME == null) {
                return !IS_VANILLA_ENTITY.get(type);
            }
            return declaresMethod(type, CAN_BE_COLLIDED_WITH_NAME, CAN_BE_COLLIDED_PARAMS);
        }
    };

    private static final ClassValue<Boolean> OVERRIDES_CAN_COLLIDE_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (CAN_COLLIDE_WITH_NAME == null) {
                return !IS_VANILLA_ENTITY.get(type);
            }
            return declaresMethod(type, CAN_COLLIDE_WITH_NAME, CAN_COLLIDE_PARAMS);
        }
    };

    static boolean isVanillaEntityClass(Class<?> type) {
        return IS_VANILLA_ENTITY.get(type);
    }

    static boolean overridesCanCollideWith(Class<?> type) {
        return OVERRIDES_CAN_COLLIDE_WITH.get(type);
    }

    private static String resolveUniqueSharedBooleanMethod(Class<?> a, Class<?> b, Class<?> c, Class<?>[] params) {
        String found = null;
        for (Method m : a.getDeclaredMethods()) {
            if (m.getReturnType() != boolean.class) continue;
            if (!java.util.Arrays.equals(m.getParameterTypes(), params)) continue;
            String name = m.getName();
            if (hasDeclaredMethod(b, name, params) && hasDeclaredMethod(c, name, params)) {
                if (found != null) return null;
                found = name;
            }
        }
        return found;
    }

    private static boolean hasDeclaredMethod(Class<?> cls, String name, Class<?>[] params) {
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getReturnType() == boolean.class && m.getName().equals(name)
                && java.util.Arrays.equals(m.getParameterTypes(), params)) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaresMethod(Class<?> cls, String name, Class<?>[] params) {
        for (Class<?> k = cls; k != null && k != Entity.class && k != Object.class; k = k.getSuperclass()) {
            if (hasDeclaredMethod(k, name, params)) return true;
        }
        return false;
    }

    private static final ClassValue<Class<?>[]> HIERARCHY_CACHE = new ClassValue<>() {
        @Override
        protected Class<?>[] computeValue(Class<?> type) {
            ReferenceOpenHashSet<Class<?>> seen = new ReferenceOpenHashSet<>();
            ArrayDeque<Class<?>> queue = new ArrayDeque<>();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                if (seen.add(c)) {
                    for (Class<?> iface : c.getInterfaces()) {
                        if (seen.add(iface)) queue.add(iface);
                    }
                }
            }
            while (!queue.isEmpty()) {
                Class<?> iface = queue.poll();
                for (Class<?> parent : iface.getInterfaces()) {
                    if (seen.add(parent)) queue.add(parent);
                }
            }
            return seen.toArray(new Class<?>[0]);
        }
    };

    private static volatile boolean enabled = readBoolean(CACHE_PROPERTY, true);
    private static volatile boolean candidatesEnabled = readBoolean(CANDIDATE_PROPERTY, false);
    private static final boolean oracleEnabled = readBoolean(ORACLE_PROPERTY, true);
    private static volatile boolean oracleTripped;
    private static volatile boolean disabledByOffThread;

    private static final Map<ServerLevel, WorldIndex> WORLDS = new IdentityHashMap<>();
    private static volatile ServerLevel lastLevel;
    private static volatile WorldIndex lastIndex;

    private static volatile boolean anyIndex;
    private static volatile boolean anyFullGrid;
    private static volatile boolean anyCollidable;
    private static volatile boolean anyItems;

    private static long queries;
    private static long candidateQueries;
    private static long emptyQueries;
    private static long emptyTypedSkips;
    private static long oracleChecks;
    private static long oracleMismatches;

    private static final ThreadLocal<Boolean> BYPASS = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<CollisionProbe> COLLISION_PROBE = ThreadLocal.withInitial(CollisionProbe::new);
    private static final ThreadLocal<ClassOtherProbe> CLASS_OTHER_PROBE = ThreadLocal.withInitial(ClassOtherProbe::new);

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
        double qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ;
        boolean error;

        @Override
        public boolean test(Entity entity) {
            if (entity == source || entity.isRemoved() || !isInWorld(entity)) return false;
            AABB box = entity.getBoundingBox();
            if (box.minX >= qMaxX || box.maxX <= qMinX
                || box.minY >= qMaxY || box.maxY <= qMinY
                || box.minZ >= qMaxZ || box.maxZ <= qMinZ) return false;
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
        clearWorlds();
        if (!value) {
            candidatesEnabled = false;
        }
    }

    public static void resetOracle() {
        oracleTripped = false;
        candidatesEnabled = readBoolean(CANDIDATE_PROPERTY, false) && oracleEnabled;
        clearWorlds();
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
        boolean next = value && !oracleTripped;
        if (next != candidatesEnabled) {
            candidatesEnabled = next;
            clearWorlds();
        }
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
            queries++;
            WorldIndex index = world(level, true);
            List<Entity> candidates = index.candidates(bounds);
            if (candidates == null) return null;

            ArrayList<Entity> result = new ArrayList<>(candidates.size());
            for (Entity entity : candidates) {
                if (entity == except || entity.isRemoved() || !isInWorld(entity)) continue;
                if (!entity.getBoundingBox().intersects(bounds)) continue;
                if (ADASTRA_MULTIPART != null && ADASTRA_MULTIPART.isInstance(entity)) return null;
                if (predicate == null || predicate.test(entity)) result.add(entity);
            }
            candidateQueries++;
            if (result.isEmpty()) emptyQueries++;

            if (shouldSampleOracle()) {
                List<Entity> vanilla = vanillaRaw(level, except, bounds, predicate);
                oracleChecks++;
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
            || !isServerThread(level)) return null;
        boolean hasParts = hasPartEntities(level);
        WorldIndex preIndex = world(level, false);
        boolean soaTypedEligible = false;
        if (preIndex != null) {
            if (preIndex.adAstraMultipartCount > 0) return null;
            if (typeTest instanceof EntityType<?> entityType) {
                if (entityType != EntityType.PLAYER) {
                    int tc = preIndex.countOfType(entityType);
                    if (tc == 0 && !hasParts) {
                        emptyTypedSkips++;
                        emptyQueries++;
                        return new ArrayList<>(0);
                    }
                    if (tc * 8 < preIndex.tracked.size()) {
                        return null;
                    }
                    soaTypedEligible = tc >= 16;
                }
            } else {
                Class<?> baseClass = typeTest.getBaseClass();
                if (baseClass != null && baseClass != Entity.class && !Player.class.isAssignableFrom(baseClass)) {
                    int classCnt = preIndex.countOfClass(baseClass);
                    if (classCnt == 0 && !hasParts) {
                        emptyTypedSkips++;
                        emptyQueries++;
                        return new ArrayList<>(0);
                    }
                    if (classCnt * 8 < preIndex.tracked.size()) {
                        return null;
                    }
                    soaTypedEligible = classCnt >= 16;
                } else if (baseClass == Entity.class) {
                    soaTypedEligible = true;
                }
            }
        }
        if (soaTypedEligible && EntitySoAManager.isPhase2Query()) {
            List<T> soaRes = EntitySoAManager.queryTyped(level, typeTest, bounds, predicate);
            if (soaRes != null) return soaRes;
        }
        if (!candidatesEnabled || hasParts) {
            return null;
        }
        long start = System.nanoTime();
        try {
            queries++;
            WorldIndex index = world(level, true);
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
            candidateQueries++;
            if (result.isEmpty()) emptyQueries++;

            if (shouldSampleOracle()) {
                List<T> vanilla = vanillaTyped(level, typeTest, bounds, predicate);
                oracleChecks++;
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

    public static Iterable<Entity> getSpawnCountableEntities(ServerLevel level) {
        if (!isEnabled() || level == null || !isServerThread(level)) return null;
        WorldIndex index = world(level, false);
        return index == null ? null : index.spawnCountable;
    }

    public static boolean hasNoCollidables(ServerLevel level) {
        if (!isEnabled() || level == null || !isServerThread(level) || hasPartEntities(level)) return false;
        WorldIndex index = world(level, false);
        return index != null && index.collidableCount == 0;
    }

    public static List<VoxelShape> collectEntityCollisions(ServerLevel level, Entity source, AABB bounds) {
        if (!isEnabled() || source == null || bounds == null
            || !isServerThread(level) || hasPartEntities(level)) return null;
        if (bounds.getSize() < 1.0E-7D) return List.of();
        WorldIndex index = world(level, false);
        if (index == null || index.adAstraMultipartCount > 0) return null;
        if (index.collidableCount == 0) return List.of();
        double qMinX = bounds.minX - 1.0E-7D;
        double qMinY = bounds.minY - 1.0E-7D;
        double qMinZ = bounds.minZ - 1.0E-7D;
        double qMaxX = bounds.maxX + 1.0E-7D;
        double qMaxY = bounds.maxY + 1.0E-7D;
        double qMaxZ = bounds.maxZ + 1.0E-7D;
        ArrayList<Entity> scratch = NephritisThreadScratch.get().collidableScratch;
        scratch.clear();
        try {
            if (!index.collectCollidables(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ, scratch)) {
                return null;
            }
            int n = scratch.size();
            if (n == 0) return List.of();
            ArrayList<VoxelShape> shapes = null;
            for (int i = 0; i < n; i++) {
                Entity e = scratch.get(i);
                if (e == source || e.isRemoved() || !isInWorld(e) || e.isSpectator()) continue;
                AABB eb = e.getBoundingBox();
                if (eb.minX >= qMaxX || eb.maxX <= qMinX
                    || eb.minY >= qMaxY || eb.maxY <= qMinY
                    || eb.minZ >= qMaxZ || eb.maxZ <= qMinZ) continue;
                if (!source.canCollideWith(e)) continue;
                if (shapes == null) shapes = new ArrayList<>(Math.min(n, 4));
                shapes.add(Shapes.create(eb));
            }
            return shapes != null ? shapes : List.of();
        } catch (Throwable ignored) {
            return null;
        } finally {
            scratch.clear();
        }
    }

    public static boolean isProvablyEmptyForCollision(ServerLevel level, Entity source, AABB bounds) {
        if (!isEnabled() || source == null || bounds == null
            || !isServerThread(level) || hasPartEntities(level)) return false;

        WorldIndex index = world(level, false);
        if (index == null) return false;
        if (index.collidableCount == 0) return true;
        long start = System.nanoTime();
        try {
            double qMinX = bounds.minX - COLLISION_EPSILON;
            double qMinY = bounds.minY - COLLISION_EPSILON;
            double qMinZ = bounds.minZ - COLLISION_EPSILON;
            double qMaxX = bounds.maxX + COLLISION_EPSILON;
            double qMaxY = bounds.maxY + COLLISION_EPSILON;
            double qMaxZ = bounds.maxZ + COLLISION_EPSILON;
            CollisionProbe probe = COLLISION_PROBE.get();
            probe.source = source;
            probe.qMinX = qMinX;
            probe.qMinY = qMinY;
            probe.qMinZ = qMinZ;
            probe.qMaxX = qMaxX;
            probe.qMaxY = qMaxY;
            probe.qMaxZ = qMaxZ;
            probe.error = false;
            try {
                int match = index.anyCollidableMatchCoords(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ, probe);
                return match == 0 && !probe.error;
            } finally {
                probe.source = null;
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
        WorldIndex index = world(level, false);
        if (index == null) return false;
        if (targetClass == ItemEntity.class) {
            if (index.itemCount <= 1) return true;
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
                return index.anyItemMatchCoords(minX, minY, minZ, maxX, maxY, maxZ, probe) == 0;
            } finally {
                probe.self = null;
                probe.targetClass = null;
            }
        }
        if (index.countOfClass(targetClass) <= 1) return true;
        if (!candidatesEnabled || index.fullGrid == null) return false;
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
            + " queries=" + queries
            + " candidate=" + candidateQueries
            + " empty=" + emptyQueries
            + " emptyTyped=" + emptyTypedSkips
            + " oracleChecks=" + oracleChecks
            + " mismatches=" + oracleMismatches;
    }

    public static void onEntityJoin(ServerLevel level, Entity entity) {
        if (level == null || entity == null) return;
        if (!isServerThread(level)) {
            tripOffThread();
            return;
        }
        if (entity instanceof Villager) {
            VillagerJobSiteIndex.onVillagerChange(level);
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
        if (entity instanceof Villager) {
            VillagerJobSiteIndex.onVillagerChange(level);
        }
        WorldIndex index = worldIfInitialized(level);
        if (index != null) index.remove(entity);
    }

    public static void onServerStopping() {
        disabledByOffThread = false;
        VillagerJobSiteIndex.onServerStopping();
        clearWorlds();
    }

    private static void tripOffThread() {
        if (!anyIndex) return;
        disabledByOffThread = true;
        clearWorlds();
    }

    private static void clearWorlds() {
        synchronized (WORLDS) {
            WORLDS.clear();
            lastLevel = null;
            lastIndex = null;
            anyIndex = false;
            anyFullGrid = false;
            anyCollidable = false;
            anyItems = false;
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        if (level == null) return;
        VillagerJobSiteIndex.onLevelUnload(level);
        synchronized (WORLDS) {
            if (WORLDS.remove(level) != null) {
                if (lastLevel == level) {
                    lastLevel = null;
                    lastIndex = null;
                }
                if (WORLDS.isEmpty()) {
                    anyIndex = false;
                    anyFullGrid = false;
                    anyCollidable = false;
                    anyItems = false;
                }
            }
        }
    }

    public static void onEntityMoved(Entity entity) {
        if (!enabled || !anyIndex || entity == null) return;
        boolean needFull = anyFullGrid;
        boolean isItem = anyItems && entity instanceof ItemEntity;
        boolean isCollidable = anyCollidable && isPotentiallyCollidable(entity);
        if (!needFull && !isItem && !isCollidable) return;
        if (!isInWorld(entity) || entity.isRemoved()) return;
        if (entity.level().isClientSide() || !(entity.level() instanceof ServerLevel level)) return;
        if (!isServerThread(level)) {
            tripOffThread();
            return;
        }
        WorldIndex index = worldIfInitialized(level);
        if (index != null) index.update(entity, needFull, isCollidable, isItem);
    }

    private static boolean isPotentiallyCollidable(Entity entity) {
        //? if >=1.21.4 {
        /*if (entity instanceof AbstractBoat || entity instanceof Shulker) return true;
        *///? } else {
        if (entity instanceof Boat || entity instanceof Shulker) return true;
        //? }
        //? if >=1.21.8 {
        /*if (entity.canBeCollidedWith(null)) return true;
        *///? } else {
        if (entity.canBeCollidedWith()) return true;
        //? }
        return !IS_VANILLA_ENTITY.get(entity.getClass()) && OVERRIDES_CAN_BE_COLLIDED_WITH.get(entity.getClass());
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
        /*return !((ServerLevelDragonPartsAccessor) level).nephritis$dragonParts().isEmpty();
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

    private static WorldIndex world(ServerLevel level, boolean needFullGrid) {
        if (lastLevel == level) {
            WorldIndex cached = lastIndex;
            if (cached != null) {
                if (needFullGrid && cached.fullGrid == null) {
                    cached.ensureFullGrid();
                    anyFullGrid = true;
                }
                return cached;
            }
        }
        synchronized (WORLDS) {
            WorldIndex index = WORLDS.get(level);
            if (index == null) {
                index = new WorldIndex(needFullGrid);
                for (Entity entity : level.getAllEntities()) index.add(entity);
                WORLDS.put(level, index);
                anyIndex = true;
                if (needFullGrid) anyFullGrid = true;
            } else if (needFullGrid && index.fullGrid == null) {
                index.ensureFullGrid();
                anyFullGrid = true;
            }
            lastLevel = level;
            lastIndex = index;
            return index;
        }
    }

    private static WorldIndex worldIfInitialized(ServerLevel level) {
        if (lastLevel == level) {
            WorldIndex cached = lastIndex;
            if (cached != null) return cached;
        }
        synchronized (WORLDS) {
            WorldIndex index = WORLDS.get(level);
            if (index != null) {
                lastLevel = level;
                lastIndex = index;
            }
            return index;
        }
    }

    private static boolean shouldSampleOracle() {
        return oracleEnabled && !oracleTripped && (queries & ORACLE_MASK) == 0L;
    }

    private static void tripOracle(String kind, ServerLevel level, AABB bounds) {
        oracleMismatches++;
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
        private final ReferenceOpenHashSet<Entity> tracked = new ReferenceOpenHashSet<>();
        private final Reference2IntOpenHashMap<Class<?>> classCounts = new Reference2IntOpenHashMap<>();
        private final Reference2IntOpenHashMap<EntityType<?>> typeCounts = new Reference2IntOpenHashMap<>();
        private final ArrayList<Entity> spawnCountable = new ArrayList<>();
        private final Reference2IntOpenHashMap<Entity> spawnCountableIdx = new Reference2IntOpenHashMap<>();
        private int adAstraMultipartCount;
        private int collidableCount;
        private ReferenceOpenHashSet<Entity> collidableSet;
        private AabbGrid<Entity> collidableGrid;
        private int itemCount;
        private AabbGrid<Entity> itemGrid;
        private AabbGrid<Entity> fullGrid;

        private WorldIndex(boolean withFullGrid) {
            this.spawnCountableIdx.defaultReturnValue(-1);
            if (withFullGrid) {
                this.fullGrid = new AabbGrid<>();
            }
        }

        private void ensureFullGrid() {
            if (fullGrid != null) return;
            AabbGrid<Entity> grid = new AabbGrid<>();
            for (Entity entity : tracked) {
                if (entity == null || entity.isRemoved()) continue;
                AABB box = entity.getBoundingBox();
                grid.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            }
            fullGrid = grid;
        }

        private int countOfClass(Class<?> cls) {
            return classCounts.getInt(cls);
        }

        private int countOfType(EntityType<?> type) {
            return typeCounts.getInt(type);
        }

        private void add(Entity entity) {
            if (entity == null || entity.isRemoved()) return;
            if (!tracked.add(entity)) return;
            for (Class<?> cls : HIERARCHY_CACHE.get(entity.getClass())) {
                classCounts.addTo(cls, 1);
            }
            EntityType<?> et = entity.getType();
            if (et != null) {
                typeCounts.addTo(et, 1);
            }
            if ((et != null && et.getCategory() != MobCategory.MISC) || !IS_VANILLA_ENTITY.get(entity.getClass())) {
                spawnCountableIdx.put(entity, spawnCountable.size());
                spawnCountable.add(entity);
            }
            if (ADASTRA_MULTIPART != null && ADASTRA_MULTIPART.isInstance(entity)) {
                adAstraMultipartCount++;
            }
            AABB box = null;
            if (isPotentiallyCollidable(entity)) {
                if (collidableSet == null) {
                    collidableSet = new ReferenceOpenHashSet<>();
                    collidableGrid = new AabbGrid<>();
                }
                if (collidableSet.add(entity)) {
                    collidableCount++;
                    anyCollidable = true;
                    box = entity.getBoundingBox();
                    collidableGrid.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                }
            }
            if (entity instanceof ItemEntity) {
                if (itemGrid == null) {
                    itemGrid = new AabbGrid<>();
                }
                itemCount++;
                anyItems = true;
                if (box == null) box = entity.getBoundingBox();
                itemGrid.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            }
            if (fullGrid != null) {
                if (box == null) box = entity.getBoundingBox();
                fullGrid.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            }
        }

        private void remove(Entity entity) {
            if (entity == null || !tracked.remove(entity)) return;
            for (Class<?> cls : HIERARCHY_CACHE.get(entity.getClass())) {
                int prev = classCounts.addTo(cls, -1);
                if (prev <= 1) classCounts.removeInt(cls);
            }
            EntityType<?> et = entity.getType();
            if (et != null) {
                int prev = typeCounts.addTo(et, -1);
                if (prev <= 1) typeCounts.removeInt(et);
            }
            int scIdx = spawnCountableIdx.removeInt(entity);
            if (scIdx >= 0) {
                int lastIdx = spawnCountable.size() - 1;
                Entity last = spawnCountable.remove(lastIdx);
                if (scIdx < lastIdx) {
                    spawnCountable.set(scIdx, last);
                    spawnCountableIdx.put(last, scIdx);
                }
            }
            if (ADASTRA_MULTIPART != null && ADASTRA_MULTIPART.isInstance(entity)) {
                adAstraMultipartCount = Math.max(0, adAstraMultipartCount - 1);
            }
            if (collidableSet != null && collidableSet.remove(entity)) {
                collidableCount = Math.max(0, collidableCount - 1);
                collidableGrid.remove(entity);
            }
            if (entity instanceof ItemEntity && itemGrid != null) {
                itemCount = Math.max(0, itemCount - 1);
                itemGrid.remove(entity);
            }
            if (fullGrid != null) {
                fullGrid.remove(entity);
            }
        }

        private void update(Entity entity, boolean checkFull, boolean checkCollidable, boolean checkItem) {
            if (entity == null || !isInWorld(entity) || entity.isRemoved()) return;
            AABB box = null;
            if (checkCollidable && collidableSet != null && collidableSet.contains(entity)) {
                box = entity.getBoundingBox();
                collidableGrid.update(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            }
            if (checkItem && itemGrid != null && entity instanceof ItemEntity) {
                if (box == null) box = entity.getBoundingBox();
                itemGrid.update(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            }
            if (checkFull && fullGrid != null) {
                if (box == null) box = entity.getBoundingBox();
                fullGrid.update(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            }
        }

        private List<Entity> candidates(AABB query) {
            if (fullGrid == null) return null;
            long start = System.nanoTime();
            try {
                ArrayList<Entity> result = new ArrayList<>();
                if (!fullGrid.collect(query.minX, query.minY, query.minZ, query.maxX, query.maxY, query.maxZ, result)) {
                    return null;
                }
                return result;
            } finally {
                NephritisProfiler.record(NephritisProfiler.Bucket.ENTITY_QUERY, start);
            }
        }

        private int anyCollidableMatchCoords(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                             Predicate<Entity> matcher) {
            if (collidableGrid == null) return 0;
            long start = System.nanoTime();
            try {
                return collidableGrid.anyMatch(minX, minY, minZ, maxX, maxY, maxZ, matcher);
            } finally {
                NephritisProfiler.record(NephritisProfiler.Bucket.ENTITY_QUERY, start);
            }
        }

        private boolean collectCollidables(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                           List<Entity> out) {
            if (collidableGrid == null) return true;
            return collidableGrid.collect(minX, minY, minZ, maxX, maxY, maxZ, out);
        }

        private int anyItemMatchCoords(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                       Predicate<Entity> matcher) {
            if (itemGrid == null) return 0;
            return itemGrid.anyMatch(minX, minY, minZ, maxX, maxY, maxZ, matcher);
        }

        private int anyMatchCoords(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                   Predicate<Entity> matcher) {
            if (fullGrid == null) return 1;
            return fullGrid.anyMatch(minX, minY, minZ, maxX, maxY, maxZ, matcher);
        }
    }
}
