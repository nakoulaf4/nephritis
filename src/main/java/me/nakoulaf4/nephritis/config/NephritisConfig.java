package me.nakoulaf4.nephritis.config;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.entity.ColliderSkip;
import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.CubeCollisionFastPath;
import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import me.nakoulaf4.nephritis.entity.ItemMergeFastPath;
import me.nakoulaf4.nephritis.entity.SensingCache;
import me.nakoulaf4.nephritis.entity.SupportingBlockFastPath;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import me.nakoulaf4.nephritis.monitor.MonitorManager;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class NephritisConfig {
    public static final String FILE_NAME = "nephritis-common.toml";

    public static final class Value<T> {
        private volatile T value;

        Value(T initial) {
            this.value = initial;
        }

        public T get() {
            return value;
        }

        public void set(T next) {
            if (next != null) {
                this.value = next;
            }
        }
    }

    public static final Value<NephritisPreset> PRESET = new Value<>(NephritisPreset.BALANCED);

    public static final Value<Boolean> PATHFINDING_ENABLED = new Value<>(NephritisPreset.BALANCED.pathfindingEnabled);
    public static final Value<Double> PATHFINDING_WEIGHT = new Value<>(NephritisPreset.BALANCED.pathfindingWeight);
    public static final Value<Boolean> PATHFINDING_SMOOTH = new Value<>(NephritisPreset.BALANCED.pathfindingSmooth);
    public static final Value<Boolean> PATHFINDING_CACHE = new Value<>(NephritisPreset.BALANCED.pathfindingCache);
    public static final Value<Integer> PATHFINDING_CACHE_TTL = new Value<>(NephritisPreset.BALANCED.pathfindingCacheTtl);
    public static final Value<Boolean> GOAL_FIELD_ENABLED = new Value<>(NephritisPreset.BALANCED.goalFieldEnabled);
    public static final Value<Boolean> GOAL_FIELD_PARTIAL = new Value<>(NephritisPreset.BALANCED.goalFieldPartialEnabled);
    public static final Value<Boolean> ASYNC_PATHFINDING = new Value<>(NephritisPreset.BALANCED.asyncPathfinding);
    public static final Value<Boolean> DISTANCE_LOD = new Value<>(NephritisPreset.BALANCED.distanceLod);
    public static final Value<Integer> GOAL_FIELD_SLOTS = new Value<>(NephritisPreset.BALANCED.goalFieldSlots);
    public static final Value<Integer> GOAL_FIELD_MAX_NODES = new Value<>(NephritisPreset.BALANCED.goalFieldMaxNodes);

    public static final Value<Boolean> CRAMMING_ENABLED = new Value<>(NephritisPreset.BALANCED.crammingEnabled);
    public static final Value<Boolean> CRAMMING_NATIVE = new Value<>(NephritisPreset.BALANCED.crammingNative);
    public static final Value<Boolean> ENTITY_QUERY_CACHE = new Value<>(NephritisPreset.BALANCED.entityQueryCache);
    public static final Value<Boolean> ENTITY_QUERY_CANDIDATES = new Value<>(NephritisPreset.BALANCED.entityQueryCandidates);
    public static final Value<Boolean> COLLIDER_SKIP = new Value<>(NephritisPreset.BALANCED.colliderSkip);
    public static final Value<Boolean> SENSING_CACHE = new Value<>(NephritisPreset.BALANCED.sensingCache);
    public static final Value<Boolean> FLUID_CHECK_SKIP = new Value<>(NephritisPreset.BALANCED.fluidCheckSkip);
    public static final Value<Boolean> SUPPORTING_BLOCK_FAST_PATH = new Value<>(NephritisPreset.BALANCED.supportingBlockFastPath);
    public static final Value<Boolean> ITEM_MERGE_FAST_PATH = new Value<>(NephritisPreset.BALANCED.itemMergeFastPath);
    public static final Value<Boolean> CUBE_COLLISION_FAST_PATH = new Value<>(NephritisPreset.BALANCED.cubeCollisionFastPath);
    public static final Value<Boolean> FAST_EXPLOSIONS = new Value<>(NephritisPreset.BALANCED.fastExplosions);
    public static final Value<Boolean> GALE_OPTIMIZATIONS = new Value<>(NephritisPreset.BALANCED.galeOptimizations);

    public static final Value<Boolean> DAB_ENABLED = new Value<>(NephritisPreset.BALANCED.dabEnabled);
    public static final Value<Integer> DAB_START_DISTANCE = new Value<>(NephritisPreset.BALANCED.dabStartDistance);
    public static final Value<Integer> DAB_MAX_TICK_FREQ = new Value<>(NephritisPreset.BALANCED.dabMaxTickFreq);

    public static final Value<Boolean> LOG_MONITORS = new Value<>(NephritisPreset.BALANCED.logMonitors);
    public static final Value<String> LITHIUM_COMPAT = new Value<>(NephritisPreset.BALANCED.lithiumCompat);

    private static volatile Path configPath;
    private static volatile boolean loaded;

    private NephritisConfig() {}

    public static synchronized void init(Path configDir) {
        if (configDir == null) return;
        configPath = configDir.resolve(FILE_NAME);
        if (Files.isRegularFile(configPath)) {
            readFile(configPath);
        } else {
            save();
        }
        loaded = true;
        applyFromConfig(true);
        Nephritis.LOGGER.debug("Nephritis config loaded ({}, preset={})", FILE_NAME, activePreset().displayName);
    }

    public static synchronized boolean reload() {
        if (configPath == null) return false;
        if (Files.isRegularFile(configPath)) {
            readFile(configPath);
        }
        loaded = true;
        applyFromConfig(false);
        Nephritis.LOGGER.debug("Nephritis config reloaded ({}, preset={})", FILE_NAME, activePreset().displayName);
        return true;
    }

    public static boolean isLoaded() {
        return loaded;
    }

    private static void readFile(Path file) {
        try {
            Map<String, String> values = new HashMap<>();
            String section = "";
            for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String line = stripComment(raw).trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("[") && line.endsWith("]")) {
                    section = line.substring(1, line.length() - 1).trim().toLowerCase(Locale.ROOT);
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String key = line.substring(0, eq).trim();
                String val = unquote(line.substring(eq + 1).trim());
                values.put(section.isEmpty() ? key : section + "." + key, val);
            }

            PRESET.set(parsePreset(values.get("general.preset"), NephritisPreset.BALANCED));

            PATHFINDING_ENABLED.set(parseBool(values.get("pathfinding.enabled"), NephritisPreset.BALANCED.pathfindingEnabled));
            PATHFINDING_WEIGHT.set(clampDouble(parseDouble(values.get("pathfinding.weight"), NephritisPreset.BALANCED.pathfindingWeight), 1.0, 3.0));
            PATHFINDING_SMOOTH.set(parseBool(values.get("pathfinding.smooth"), NephritisPreset.BALANCED.pathfindingSmooth));
            PATHFINDING_CACHE.set(parseBool(values.get("pathfinding.sharedCache"), NephritisPreset.BALANCED.pathfindingCache));
            PATHFINDING_CACHE_TTL.set(clampInt(parseInt(values.get("pathfinding.cacheTtlTicks"), NephritisPreset.BALANCED.pathfindingCacheTtl), 60, 6000));
            GOAL_FIELD_ENABLED.set(parseBool(values.get("pathfinding.goalFieldEnabled"), NephritisPreset.BALANCED.goalFieldEnabled));
            GOAL_FIELD_PARTIAL.set(parseBool(values.get("pathfinding.goalFieldPartialEnabled"), NephritisPreset.BALANCED.goalFieldPartialEnabled));
            ASYNC_PATHFINDING.set(parseBool(values.get("pathfinding.asyncGoalField"), NephritisPreset.BALANCED.asyncPathfinding));
            DISTANCE_LOD.set(parseBool(values.get("pathfinding.distanceLod"), NephritisPreset.BALANCED.distanceLod));
            GOAL_FIELD_SLOTS.set(clampInt(parseInt(values.get("pathfinding.goalFieldSlots"), NephritisPreset.BALANCED.goalFieldSlots), 1, 1024));
            GOAL_FIELD_MAX_NODES.set(clampInt(parseInt(values.get("pathfinding.goalFieldMaxNodes"), NephritisPreset.BALANCED.goalFieldMaxNodes), 256, 8192));

            CRAMMING_ENABLED.set(parseBool(values.get("entities.crammingEnabled"), NephritisPreset.BALANCED.crammingEnabled));
            CRAMMING_NATIVE.set(parseBool(values.get("entities.crammingNative"), NephritisPreset.BALANCED.crammingNative));
            ENTITY_QUERY_CACHE.set(parseBool(values.get("entities.entityQueryCache"), NephritisPreset.BALANCED.entityQueryCache));
            ENTITY_QUERY_CANDIDATES.set(parseBool(values.get("entities.entityQueryCandidates"), NephritisPreset.BALANCED.entityQueryCandidates));
            COLLIDER_SKIP.set(parseBool(values.get("entities.colliderSkip"), NephritisPreset.BALANCED.colliderSkip));
            SENSING_CACHE.set(parseBool(values.get("entities.sensingCache"), NephritisPreset.BALANCED.sensingCache));
            FLUID_CHECK_SKIP.set(parseBool(values.get("entities.fluidCheckSkip"), NephritisPreset.BALANCED.fluidCheckSkip));
            SUPPORTING_BLOCK_FAST_PATH.set(parseBool(values.get("entities.supportingBlockFastPath"), NephritisPreset.BALANCED.supportingBlockFastPath));
            ITEM_MERGE_FAST_PATH.set(parseBool(values.get("entities.itemMergeFastPath"), NephritisPreset.BALANCED.itemMergeFastPath));
            CUBE_COLLISION_FAST_PATH.set(parseBool(values.get("entities.cubeCollisionFastPath"), NephritisPreset.BALANCED.cubeCollisionFastPath));
            FAST_EXPLOSIONS.set(parseBool(values.get("entities.fastExplosions"), NephritisPreset.BALANCED.fastExplosions));
            GALE_OPTIMIZATIONS.set(parseBool(values.get("entities.galeOptimizations"), NephritisPreset.BALANCED.galeOptimizations));
            DAB_ENABLED.set(parseBool(values.get("entities.dabEnabled"), NephritisPreset.BALANCED.dabEnabled));
            DAB_START_DISTANCE.set(clampInt(parseInt(values.get("entities.dabStartDistance"), NephritisPreset.BALANCED.dabStartDistance), 12, 64));
            DAB_MAX_TICK_FREQ.set(clampInt(parseInt(values.get("entities.dabMaxTickFreq"), NephritisPreset.BALANCED.dabMaxTickFreq), 2, 40));

            LOG_MONITORS.set(parseBool(values.get("compatibility.logMonitors"), NephritisPreset.BALANCED.logMonitors));
            LITHIUM_COMPAT.set(parseOption(values.get("compatibility.lithiumCompat"), NephritisPreset.BALANCED.lithiumCompat, "auto", "force", "off"));
        } catch (IOException e) {
            Nephritis.LOGGER.warn("Failed to read {}; using defaults", file, e);
        }
    }

    public static void applyFromConfig(boolean respectSystemProperties) {
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding")) {
            JpsPathEngine.setEnabled(PATHFINDING_ENABLED.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.weight")) {
            JpsPathEngine.setWeight(PATHFINDING_WEIGHT.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.smooth")) {
            JpsPathEngine.setSmooth(PATHFINDING_SMOOTH.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.cache")) {
            JpsPathEngine.setCache(PATHFINDING_CACHE.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.cacheTtl")) {
            JpsPathEngine.setCacheTtl(PATHFINDING_CACHE_TTL.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.goalfield")) {
            JpsPathEngine.setGoalFieldEnabled(GOAL_FIELD_ENABLED.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.goalfield.partial")) {
            JpsPathEngine.setGoalFieldPartialEnabled(GOAL_FIELD_PARTIAL.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.async")) {
            JpsPathEngine.setAsyncPathfinding(ASYNC_PATHFINDING.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.distanceLod")) {
            JpsPathEngine.setDistanceLod(DISTANCE_LOD.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.goalfield.slots")) {
            JpsPathEngine.setGoalFieldSlots(GOAL_FIELD_SLOTS.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.pathfinding.goalfield.maxNodes")) {
            JpsPathEngine.setGoalFieldMaxNodes(GOAL_FIELD_MAX_NODES.get());
        }

        CrammingDispatcher.setEnabled(CRAMMING_ENABLED.get());
        if (!respectSystemProperties || !hasProp("nephritis.native.backend")) {
            CrammingDispatcher.setNativePreferred(CRAMMING_NATIVE.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entityquery.cache")) {
            EntityQueryIndex.setEnabled(ENTITY_QUERY_CACHE.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entityquery.candidates")) {
            if (ENTITY_QUERY_CACHE.get()) {
                EntityQueryIndex.setCandidatesEnabled(ENTITY_QUERY_CANDIDATES.get());
            } else {
                EntityQueryIndex.setCandidatesEnabled(false);
            }
        }
        if (!respectSystemProperties || !hasProp("nephritis.entityquery.colliderskip")) {
            ColliderSkip.setEnabled(COLLIDER_SKIP.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.sensing.cache")) {
            SensingCache.setEnabled(SENSING_CACHE.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.fluidskip")) {
            FluidCheckSkip.setEnabled(FLUID_CHECK_SKIP.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.supportingfastpath")) {
            SupportingBlockFastPath.setEnabled(SUPPORTING_BLOCK_FAST_PATH.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.itemmerge")) {
            ItemMergeFastPath.setEnabled(ITEM_MERGE_FAST_PATH.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.cubecollision")) {
            CubeCollisionFastPath.setEnabled(CUBE_COLLISION_FAST_PATH.get());
        }
        if (!respectSystemProperties || !ExplosionOptimizer.hasExplicitProperty()) {
            ExplosionOptimizer.setEnabled(FAST_EXPLOSIONS.get());
        }
        if (!respectSystemProperties || !GaleOptimizations.hasExplicitProperty()) {
            GaleOptimizations.setEnabled(GALE_OPTIMIZATIONS.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.dab")) {
            DynamicAiThrottle.setEnabled(DAB_ENABLED.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.dab.startDistance")) {
            DynamicAiThrottle.setStartDistance(DAB_START_DISTANCE.get());
        }
        if (!respectSystemProperties || !hasProp("nephritis.entity.dab.maxTickFreq")) {
            DynamicAiThrottle.setMaxTickFreq(DAB_MAX_TICK_FREQ.get());
        }

        MonitorManager.setEnabled(LOG_MONITORS.get());
    }

    public static void applyPreset(NephritisPreset preset, boolean saveToDisk) {
        if (preset == null || preset == NephritisPreset.CUSTOM) return;
        PRESET.set(preset);
        PATHFINDING_ENABLED.set(preset.pathfindingEnabled);
        PATHFINDING_WEIGHT.set(preset.pathfindingWeight);
        PATHFINDING_SMOOTH.set(preset.pathfindingSmooth);
        PATHFINDING_CACHE.set(preset.pathfindingCache);
        PATHFINDING_CACHE_TTL.set(preset.pathfindingCacheTtl);
        GOAL_FIELD_ENABLED.set(preset.goalFieldEnabled);
        GOAL_FIELD_PARTIAL.set(preset.goalFieldPartialEnabled);
        ASYNC_PATHFINDING.set(preset.asyncPathfinding);
        DISTANCE_LOD.set(preset.distanceLod);
        GOAL_FIELD_SLOTS.set(preset.goalFieldSlots);
        GOAL_FIELD_MAX_NODES.set(preset.goalFieldMaxNodes);
        CRAMMING_ENABLED.set(preset.crammingEnabled);
        CRAMMING_NATIVE.set(preset.crammingNative);
        ENTITY_QUERY_CACHE.set(preset.entityQueryCache);
        ENTITY_QUERY_CANDIDATES.set(preset.entityQueryCandidates);
        COLLIDER_SKIP.set(preset.colliderSkip);
        SENSING_CACHE.set(preset.sensingCache);
        FLUID_CHECK_SKIP.set(preset.fluidCheckSkip);
        SUPPORTING_BLOCK_FAST_PATH.set(preset.supportingBlockFastPath);
        ITEM_MERGE_FAST_PATH.set(preset.itemMergeFastPath);
        CUBE_COLLISION_FAST_PATH.set(preset.cubeCollisionFastPath);
        FAST_EXPLOSIONS.set(preset.fastExplosions);
        GALE_OPTIMIZATIONS.set(preset.galeOptimizations);
        DAB_ENABLED.set(preset.dabEnabled);
        DAB_START_DISTANCE.set(preset.dabStartDistance);
        DAB_MAX_TICK_FREQ.set(preset.dabMaxTickFreq);
        LOG_MONITORS.set(preset.logMonitors);
        LITHIUM_COMPAT.set(preset.lithiumCompat);
        applyFromConfig(false);
        if (saveToDisk) save();
    }

    public static boolean captureRuntimeAndSave() {
        PATHFINDING_ENABLED.set(JpsPathEngine.isEnabled());
        PATHFINDING_WEIGHT.set(JpsPathEngine.getWeight());
        PATHFINDING_SMOOTH.set(JpsPathEngine.isSmooth());
        PATHFINDING_CACHE.set(JpsPathEngine.isCache());
        PATHFINDING_CACHE_TTL.set((int) Math.max(60L, Math.min(6000L, JpsPathEngine.getCacheTtl())));
        GOAL_FIELD_ENABLED.set(JpsPathEngine.isGoalFieldEnabled());
        GOAL_FIELD_PARTIAL.set(JpsPathEngine.isGoalFieldPartialEnabled());
        ASYNC_PATHFINDING.set(JpsPathEngine.isAsyncPathfinding());
        DISTANCE_LOD.set(JpsPathEngine.isDistanceLod());
        GOAL_FIELD_SLOTS.set(JpsPathEngine.getGoalFieldSlots());
        GOAL_FIELD_MAX_NODES.set(JpsPathEngine.getGoalFieldMaxNodes());
        CRAMMING_ENABLED.set(CrammingDispatcher.isEnabled());
        CRAMMING_NATIVE.set(CrammingDispatcher.isNativePreferred());
        ENTITY_QUERY_CACHE.set(EntityQueryIndex.isEnabled());
        ENTITY_QUERY_CANDIDATES.set(EntityQueryIndex.isCandidatesEnabled());
        COLLIDER_SKIP.set(ColliderSkip.isEnabled());
        SENSING_CACHE.set(SensingCache.isEnabled());
        FLUID_CHECK_SKIP.set(FluidCheckSkip.isEnabled());
        SUPPORTING_BLOCK_FAST_PATH.set(SupportingBlockFastPath.isEnabled());
        ITEM_MERGE_FAST_PATH.set(ItemMergeFastPath.isEnabled());
        CUBE_COLLISION_FAST_PATH.set(CubeCollisionFastPath.isEnabled());
        FAST_EXPLOSIONS.set(ExplosionOptimizer.isEnabled());
        GALE_OPTIMIZATIONS.set(GaleOptimizations.isEnabled());
        DAB_ENABLED.set(DynamicAiThrottle.isEnabled());
        DAB_START_DISTANCE.set(DynamicAiThrottle.getStartDistance());
        DAB_MAX_TICK_FREQ.set(DynamicAiThrottle.getMaxTickFreq());
        LOG_MONITORS.set(MonitorManager.isEnabled());
        PRESET.set(detectMatchingPreset());
        return save();
    }

    public static synchronized boolean save() {
        if (configPath == null) return false;
        try {
            Path parent = configPath.getParent();
            if (parent != null) Files.createDirectories(parent);
            StringBuilder sb = new StringBuilder(1024);
            sb.append("[general]\n");
            sb.append("preset = \"").append(detectMatchingPreset().name()).append("\"\n\n");

            sb.append("[pathfinding]\n");
            sb.append("enabled = ").append(PATHFINDING_ENABLED.get()).append('\n');
            sb.append("weight = ").append(String.format(Locale.ROOT, "%.2f", PATHFINDING_WEIGHT.get())).append('\n');
            sb.append("smooth = ").append(PATHFINDING_SMOOTH.get()).append('\n');
            sb.append("sharedCache = ").append(PATHFINDING_CACHE.get()).append('\n');
            sb.append("cacheTtlTicks = ").append(PATHFINDING_CACHE_TTL.get()).append('\n');
            sb.append("goalFieldEnabled = ").append(GOAL_FIELD_ENABLED.get()).append('\n');
            sb.append("goalFieldPartialEnabled = ").append(GOAL_FIELD_PARTIAL.get()).append('\n');
            sb.append("asyncGoalField = ").append(ASYNC_PATHFINDING.get()).append('\n');
            sb.append("distanceLod = ").append(DISTANCE_LOD.get()).append('\n');
            sb.append("goalFieldSlots = ").append(GOAL_FIELD_SLOTS.get()).append('\n');
            sb.append("goalFieldMaxNodes = ").append(GOAL_FIELD_MAX_NODES.get()).append("\n\n");

            sb.append("[entities]\n");
            sb.append("crammingEnabled = ").append(CRAMMING_ENABLED.get()).append('\n');
            sb.append("crammingNative = ").append(CRAMMING_NATIVE.get()).append('\n');
            sb.append("entityQueryCache = ").append(ENTITY_QUERY_CACHE.get()).append('\n');
            sb.append("entityQueryCandidates = ").append(ENTITY_QUERY_CANDIDATES.get()).append('\n');
            sb.append("colliderSkip = ").append(COLLIDER_SKIP.get()).append('\n');
            sb.append("sensingCache = ").append(SENSING_CACHE.get()).append('\n');
            sb.append("fluidCheckSkip = ").append(FLUID_CHECK_SKIP.get()).append('\n');
            sb.append("supportingBlockFastPath = ").append(SUPPORTING_BLOCK_FAST_PATH.get()).append('\n');
            sb.append("itemMergeFastPath = ").append(ITEM_MERGE_FAST_PATH.get()).append('\n');
            sb.append("cubeCollisionFastPath = ").append(CUBE_COLLISION_FAST_PATH.get()).append('\n');
            sb.append("fastExplosions = ").append(FAST_EXPLOSIONS.get()).append('\n');
            sb.append("galeOptimizations = ").append(GALE_OPTIMIZATIONS.get()).append('\n');
            sb.append("dabEnabled = ").append(DAB_ENABLED.get()).append('\n');
            sb.append("dabStartDistance = ").append(DAB_START_DISTANCE.get()).append('\n');
            sb.append("dabMaxTickFreq = ").append(DAB_MAX_TICK_FREQ.get()).append("\n\n");

            sb.append("[compatibility]\n");
            sb.append("logMonitors = ").append(LOG_MONITORS.get()).append('\n');
            sb.append("lithiumCompat = \"").append(LITHIUM_COMPAT.get()).append("\"\n");

            Path tmp = configPath.resolveSibling(FILE_NAME + ".tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, configPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, configPath, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            Nephritis.LOGGER.error("Failed to save {}", FILE_NAME, e);
            return false;
        }
    }

    public static NephritisPreset activePreset() {
        return detectMatchingPreset();
    }

    public static NephritisPreset detectMatchingPreset() {
        for (NephritisPreset p : NephritisPreset.selectable()) {
            if (matches(p)) return p;
        }
        return NephritisPreset.CUSTOM;
    }

    private static boolean matches(NephritisPreset p) {
        return PATHFINDING_ENABLED.get() == p.pathfindingEnabled
            && Math.abs(PATHFINDING_WEIGHT.get() - p.pathfindingWeight) < 1e-4
            && PATHFINDING_SMOOTH.get() == p.pathfindingSmooth
            && PATHFINDING_CACHE.get() == p.pathfindingCache
            && PATHFINDING_CACHE_TTL.get() == p.pathfindingCacheTtl
            && GOAL_FIELD_ENABLED.get() == p.goalFieldEnabled
            && GOAL_FIELD_PARTIAL.get() == p.goalFieldPartialEnabled
            && ASYNC_PATHFINDING.get() == p.asyncPathfinding
            && DISTANCE_LOD.get() == p.distanceLod
            && GOAL_FIELD_SLOTS.get() == p.goalFieldSlots
            && GOAL_FIELD_MAX_NODES.get() == p.goalFieldMaxNodes
            && CRAMMING_ENABLED.get() == p.crammingEnabled
            && CRAMMING_NATIVE.get() == p.crammingNative
            && ENTITY_QUERY_CACHE.get() == p.entityQueryCache
            && ENTITY_QUERY_CANDIDATES.get() == p.entityQueryCandidates
            && COLLIDER_SKIP.get() == p.colliderSkip
            && SENSING_CACHE.get() == p.sensingCache
            && FLUID_CHECK_SKIP.get() == p.fluidCheckSkip
            && SUPPORTING_BLOCK_FAST_PATH.get() == p.supportingBlockFastPath
            && ITEM_MERGE_FAST_PATH.get() == p.itemMergeFastPath
            && CUBE_COLLISION_FAST_PATH.get() == p.cubeCollisionFastPath
            && FAST_EXPLOSIONS.get() == p.fastExplosions
            && GALE_OPTIMIZATIONS.get() == p.galeOptimizations
            && DAB_ENABLED.get() == p.dabEnabled
            && DAB_START_DISTANCE.get() == p.dabStartDistance
            && DAB_MAX_TICK_FREQ.get() == p.dabMaxTickFreq
            && LOG_MONITORS.get() == p.logMonitors
            && LITHIUM_COMPAT.get().equalsIgnoreCase(p.lithiumCompat);
    }

    public static List<String> summaryLines() {
        List<String> lines = new ArrayList<>();
        lines.add("Nephritis config (" + FILE_NAME + "), preset=" + activePreset().displayName);
        lines.add(String.format(Locale.ROOT,
            "  Pathfinding: %s, weight=%.2f, smooth=%s, cache=%s (ttl=%dt)",
            onOff(JpsPathEngine.isEnabled()), JpsPathEngine.getWeight(), onOff(JpsPathEngine.isSmooth()),
            onOff(JpsPathEngine.isCache()), JpsPathEngine.getCacheTtl()));
        lines.add(String.format(Locale.ROOT,
            "  GoalField: %s, partial=%s, async=%s, distanceLod=%s, slots=%d, maxNodes=%d",
            onOff(JpsPathEngine.isGoalFieldEnabled()), onOff(JpsPathEngine.isGoalFieldPartialEnabled()),
            onOff(JpsPathEngine.isAsyncPathfinding()), onOff(JpsPathEngine.isDistanceLod()),
            JpsPathEngine.getGoalFieldSlots(), JpsPathEngine.getGoalFieldMaxNodes()));
        lines.add(String.format(Locale.ROOT,
            "  Entities: cramming=%s (native=%s), entityQuery=%s (candidates=%s), colliderSkip=%s, sensing=%s, fluidSkip=%s, supportFast=%s, itemMerge=%s, cubeCollide=%s, explosions=%s, gale=%s",
            onOff(CrammingDispatcher.isEnabled()), onOff(CrammingDispatcher.isNativePreferred()),
            onOff(EntityQueryIndex.isEnabled()), onOff(EntityQueryIndex.isCandidatesEnabled()),
            onOff(ColliderSkip.isEnabled()), onOff(SensingCache.isEnabled()),
            onOff(FluidCheckSkip.isEnabled()), onOff(SupportingBlockFastPath.isEnabled()),
            onOff(ItemMergeFastPath.isEnabled()), onOff(CubeCollisionFastPath.isEnabled()),
            onOff(ExplosionOptimizer.isEnabled()), onOff(GaleOptimizations.isEnabled())));
        lines.add(String.format(Locale.ROOT,
            "  AI & Compat: dab=%s (startDist=%d, maxFreq=%d), logMonitors=%s, lithiumCompat=%s",
            onOff(DynamicAiThrottle.isEnabled()), DynamicAiThrottle.getStartDistance(), DynamicAiThrottle.getMaxTickFreq(),
            onOff(MonitorManager.isEnabled()), LITHIUM_COMPAT.get()));
        return lines;
    }

    private static String stripComment(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (c == '#' && !inQuotes) return line.substring(0, i);
        }
        return line;
    }

    private static String unquote(String val) {
        if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
            return val.substring(1, val.length() - 1).trim();
        }
        return val;
    }

    private static boolean parseBool(String raw, boolean fallback) {
        if (raw == null) return fallback;
        if ("true".equalsIgnoreCase(raw)) return true;
        if ("false".equalsIgnoreCase(raw)) return false;
        return fallback;
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null) return fallback;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double parseDouble(String raw, double fallback) {
        if (raw == null) return fallback;
        try {
            double v = Double.parseDouble(raw.trim());
            return Double.isFinite(v) ? v : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String parseOption(String raw, String fallback, String... allowed) {
        if (raw == null) return fallback;
        for (String opt : allowed) {
            if (opt.equalsIgnoreCase(raw)) return opt;
        }
        return fallback;
    }

    private static NephritisPreset parsePreset(String raw, NephritisPreset fallback) {
        if (raw == null) return fallback;
        try {
            return NephritisPreset.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double clampDouble(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static boolean hasProp(String key) {
        return System.getProperty(key) != null;
    }

    private static String onOff(boolean v) {
        return v ? "ON" : "OFF";
    }
}
