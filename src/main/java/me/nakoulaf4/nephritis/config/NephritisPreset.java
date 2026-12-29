package me.nakoulaf4.nephritis.config;

import java.util.Locale;

public enum NephritisPreset {
    BALANCED(
        "balanced",
        "Balanced",
        "Recommended default: Rust/JNI cramming, JPS + async GoalField (512 compact slots), bit-exact Explosions, Sensing/Fluid/Support/ItemMerge fast-paths.",
        true, 1.5, true, true, 1200,
        true, true, true, false, 512, 5120,
        true, true, true, false, true,
        true, true, true, true, true, true, true,
        false, 24, 20,
        false, "auto"
    ),
    MAX_PERFORMANCE(
        "max_performance",
        "Max Perf",
        "Maximum TPS for high-entity worlds: async GoalField (768 compact slots), Distance LOD, slowdown DAB, bit-exact Explosions, Gale opts.",
        true, 1.5, true, true, 1200,
        true, true, true, true, 768, 5120,
        true, true, true, false, true,
        true, true, true, true, true, true, true,
        true, 24, 20,
        false, "auto"
    ),
    VANILLA_SAFE(
        "vanilla_safe",
        "Vanilla Safe",
        "Strict optimal pathfinding (weight=1.0), sync reachable-only GoalField (32 compact slots), bit-exact Explosions, Gale opts & Fluid/Support/ItemMerge fast-paths.",
        true, 1.0, true, true, 400,
        true, false, false, false, 32, 2500,
        true, true, true, false, true,
        false, true, true, true, true, true, true,
        false, 24, 20,
        false, "auto"
    ),
    COMPATIBILITY(
        "compatibility",
        "Compatibility",
        "Minimal-intrusion profile for heavily modded packs or bisecting issues: Cramming + base JPS active.",
        true, 1.25, false, true, 300,
        false, false, false, false, 16, 1500,
        true, true, false, false, false,
        false, false, false, false, false, false, false,
        false, 24, 20,
        false, "auto"
    ),
    CUSTOM(
        "custom",
        "Custom",
        "User-customized settings.",
        true, 1.5, true, true, 600,
        true, true, true, false, 512, 5120,
        true, true, true, false, true,
        true, true, true, true, true, true, true,
        false, 24, 20,
        false, "auto"
    );

    public final String id;
    public final String displayName;
    public final String description;

    public final boolean pathfindingEnabled;
    public final double pathfindingWeight;
    public final boolean pathfindingSmooth;
    public final boolean pathfindingCache;
    public final int pathfindingCacheTtl;

    public final boolean goalFieldEnabled;
    public final boolean goalFieldPartialEnabled;
    public final boolean asyncPathfinding;
    public final boolean distanceLod;
    public final int goalFieldSlots;
    public final int goalFieldMaxNodes;

    public final boolean crammingEnabled;
    public final boolean crammingNative;
    public final boolean entityQueryCache;
    public final boolean entityQueryCandidates;
    public final boolean colliderSkip;
    public final boolean sensingCache;
    public final boolean fluidCheckSkip;
    public final boolean supportingBlockFastPath;
    public final boolean itemMergeFastPath;
    public final boolean cubeCollisionFastPath;
    public final boolean fastExplosions;
    public final boolean galeOptimizations;

    public final boolean dabEnabled;
    public final int dabStartDistance;
    public final int dabMaxTickFreq;

    public final boolean logMonitors;
    public final String lithiumCompat;

    NephritisPreset(
        String id, String displayName, String description,
        boolean pathfindingEnabled, double pathfindingWeight, boolean pathfindingSmooth,
        boolean pathfindingCache, int pathfindingCacheTtl,
        boolean goalFieldEnabled, boolean goalFieldPartialEnabled, boolean asyncPathfinding,
        boolean distanceLod, int goalFieldSlots, int goalFieldMaxNodes,
        boolean crammingEnabled, boolean crammingNative, boolean entityQueryCache,
        boolean entityQueryCandidates, boolean colliderSkip,
        boolean sensingCache, boolean fluidCheckSkip, boolean supportingBlockFastPath,
        boolean itemMergeFastPath, boolean cubeCollisionFastPath, boolean fastExplosions, boolean galeOptimizations,
        boolean dabEnabled, int dabStartDistance, int dabMaxTickFreq,
        boolean logMonitors, String lithiumCompat
    ) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
        this.pathfindingEnabled = pathfindingEnabled;
        this.pathfindingWeight = pathfindingWeight;
        this.pathfindingSmooth = pathfindingSmooth;
        this.pathfindingCache = pathfindingCache;
        this.pathfindingCacheTtl = pathfindingCacheTtl;
        this.goalFieldEnabled = goalFieldEnabled;
        this.goalFieldPartialEnabled = goalFieldPartialEnabled;
        this.asyncPathfinding = asyncPathfinding;
        this.distanceLod = distanceLod;
        this.goalFieldSlots = goalFieldSlots;
        this.goalFieldMaxNodes = goalFieldMaxNodes;
        this.crammingEnabled = crammingEnabled;
        this.crammingNative = crammingNative;
        this.entityQueryCache = entityQueryCache;
        this.entityQueryCandidates = entityQueryCandidates;
        this.colliderSkip = colliderSkip;
        this.sensingCache = sensingCache;
        this.fluidCheckSkip = fluidCheckSkip;
        this.supportingBlockFastPath = supportingBlockFastPath;
        this.itemMergeFastPath = itemMergeFastPath;
        this.cubeCollisionFastPath = cubeCollisionFastPath;
        this.fastExplosions = fastExplosions;
        this.galeOptimizations = galeOptimizations;
        this.dabEnabled = dabEnabled;
        this.dabStartDistance = dabStartDistance;
        this.dabMaxTickFreq = dabMaxTickFreq;
        this.logMonitors = logMonitors;
        this.lithiumCompat = lithiumCompat;
    }

    public static NephritisPreset[] selectable() {
        return new NephritisPreset[] { BALANCED, MAX_PERFORMANCE, VANILLA_SAFE, COMPATIBILITY };
    }

    public static NephritisPreset byName(String raw) {
        if (raw == null) return null;
        String key = raw.trim().toLowerCase(Locale.ROOT);
        for (NephritisPreset p : selectable()) {
            if (p.id.equals(key) || p.name().toLowerCase(Locale.ROOT).equals(key)) {
                return p;
            }
        }
        return null;
    }
}
