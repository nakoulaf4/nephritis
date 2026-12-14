package me.nakoulaf4.nephritis.config;

import java.util.Locale;

public enum NephritisPreset {
    BALANCED(
        "balanced",
        "Balanced",
        "Recommended default: Cramming Rust/JNI, JPS + async GoalField (16 slots), Sensing/Fluid/Support fast-paths.",
        true, 1.5, true, true, 600, "auto",
        true, true, true, false, 16, 2500,
        true, true, true, false, true,
        true, true, true,
        false, 16, 4,
        false, "auto"
    ),
    MAX_PERFORMANCE(
        "max_performance",
        "Max Perf",
        "Maximum TPS for high-entity arenas and busy servers: async GoalField (24 slots, 3500 nodes), Distance LOD, EntityQuery candidates, ChunkForce.",
        true, 1.5, true, true, 1200, "auto",
        true, true, true, true, 24, 3500,
        true, true, true, true, true,
        true, true, true,
        true, 24, 6,
        false, "auto"
    ),
    VANILLA_SAFE(
        "vanilla_safe",
        "Vanilla Safe",
        "Strict optimal pathfinding (weight=1.0), sync reachable-only GoalField (8 slots), exact Fluid/Support fast-paths.",
        true, 1.0, true, true, 400, "auto",
        true, false, false, false, 8, 1500,
        true, true, true, false, true,
        false, true, true,
        false, 8, 3,
        false, "auto"
    ),
    COMPATIBILITY(
        "compatibility",
        "Compatibility",
        "Minimal-intrusion profile for heavily modded packs or bisecting issues: Cramming + base JPS active.",
        true, 1.25, false, true, 300, "off",
        false, false, false, false, 4, 1500,
        true, true, false, false, false,
        false, false, false,
        false, 8, 3,
        false, "auto"
    ),
    CUSTOM(
        "custom",
        "Custom",
        "User-customized settings.",
        true, 1.5, true, true, 600, "auto",
        true, true, true, false, 16, 2500,
        true, true, true, false, true,
        true, true, true,
        false, 16, 4,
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
    public final String pathfindingSessions;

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

    public final boolean chunkForceEnabled;
    public final int chunkForceInflight;
    public final int chunkForceLead;

    public final boolean logMonitors;
    public final String lithiumCompat;

    NephritisPreset(
        String id, String displayName, String description,
        boolean pathfindingEnabled, double pathfindingWeight, boolean pathfindingSmooth,
        boolean pathfindingCache, int pathfindingCacheTtl, String pathfindingSessions,
        boolean goalFieldEnabled, boolean goalFieldPartialEnabled, boolean asyncPathfinding,
        boolean distanceLod, int goalFieldSlots, int goalFieldMaxNodes,
        boolean crammingEnabled, boolean crammingNative, boolean entityQueryCache,
        boolean entityQueryCandidates, boolean colliderSkip,
        boolean sensingCache, boolean fluidCheckSkip, boolean supportingBlockFastPath,
        boolean chunkForceEnabled, int chunkForceInflight, int chunkForceLead,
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
        this.pathfindingSessions = pathfindingSessions;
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
        this.chunkForceEnabled = chunkForceEnabled;
        this.chunkForceInflight = chunkForceInflight;
        this.chunkForceLead = chunkForceLead;
        this.logMonitors = logMonitors;
        this.lithiumCompat = lithiumCompat;
    }

    public static NephritisPreset[] selectable() {
        return new NephritisPreset[] { BALANCED, MAX_PERFORMANCE, VANILLA_SAFE, COMPATIBILITY };
    }

    public static NephritisPreset byName(String name) {
        if (name == null) return null;
        String norm = name.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (NephritisPreset preset : values()) {
            if (preset.id.equals(norm) || preset.name().equalsIgnoreCase(norm)) {
                return preset;
            }
        }
        return null;
    }
}
