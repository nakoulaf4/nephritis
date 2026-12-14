<p align="center">
  <img src="docs/logo.gif" alt="Nephritis" width="180" />
</p>

<h1 align="center">Nephritis</h1>

Nephritis is a server- and client-side performance mod for Minecraft (`1.20.1` through `26.1.2`) targeting Forge, NeoForge, and Fabric from a single Stonecutter codebase.

It focuses on the main-thread hotspots that hit high-entity worlds and busy servers hardest: mob pathfinding, entity cramming, line-of-sight checks, fluid section scans, supporting-block lookups, spatial entity collisions, idle block-entity ticking, and hopper slot scans. No JVM flags are required — the bundled Rust library loads automatically via JNI on startup (Windows x64, Linux x64/ARM64, macOS ARM64) and falls back to pure Java on unsupported platforms.

## Supported Versions

| Minecraft | Range | Forge / NeoForge | Fabric | Universal JAR |
|---|---|---|---|---|
| 1.20.1 | `1.20–1.20.1` | Forge `47.4+` | Fabric Loader `0.16+` | `nephritis-1.1.0+mc1.20.1-universal.jar` |
| 1.21.1 | `1.21–1.21.1` | NeoForge `21.1+` | Fabric Loader `0.16+` | `nephritis-1.1.0+mc1.21.1-universal.jar` |
| 1.21.4 | `1.21.4` | NeoForge `21.4+` | Fabric Loader `0.16+` | `nephritis-1.1.0+mc1.21.4-universal.jar` |
| 1.21.11 | `1.21.11` | NeoForge `21.11+` | Fabric Loader `0.16+` | `nephritis-1.1.0+mc1.21.11-universal.jar` |
| 26.1.2 | `26.1–26.1.x` | NeoForge `26.1+` | Fabric Loader `0.16+` | `nephritis-1.1.0+mc26.1.2-universal.jar` |

Standalone loader JARs (`-forge`, `-neoforge`, `-fabric`) and merged per-version universal JARs (`-universal`, bundling Fabric + Forge/NeoForge via native Jar-in-Jar) are both produced by the build.

## What It Optimizes

- **Pathfinding (Weighted JPS + Shared Cell Cache + Async GoalField + Distance LOD):** Replaces vanilla `PathFinder`'s A* search for walking mobs (`WalkNodeEvaluator`) while delegating block classification and malus pricing back to vanilla so modded blocks and custom mob rules still work. When a crowd chases the same target (including unreachable or caged targets), Nephritis builds a shared reverse shortest-path tree (`GoalField`) off-thread on an immutable snapshot of the shared cell cache, with automatic synchronous fallback if the snapshot is cold or stale. Optional distance-based node-budget LOD (`Max Perf` preset) scales budgets down for mobs far from players. See [docs/PATHFINDING.md](docs/PATHFINDING.md).
- **Entity Cramming (Rust SIMD / JNI + Tracked Mob List):** Batches `LivingEntity#pushEntities` once per server tick per level using an O(1) tracked mob list, zero-allocation native input packing, and an AVX2/NEON-accelerated Rust kernel (loaded via JNI out of the box, optional Nalim bridge, or automatic pure-Java fallback).
- **Line-of-Sight Fast DDA & Sensing Cache:** Accelerates `LivingEntity#hasLineOfSight` with an exact zero-allocation DDA raycaster (chunk/section caching, direct `AIR` skip, zero `getFluidState` calls for `Fluid.NONE`) backed by a per-mob `Sensing` cache invalidated on movement or intervening block changes.
- **Per-Section Fluid Check Fast-Skip (`1.20.1`–`1.21.11`):** Tracks a lazy fluid block count per `LevelChunkSection` so `Entity#updateFluidHeightAndDoFluidPushing` skips block-by-block scans whenever overlapping sections contain zero fluid blocks (automatically disabled on `26.1+`, where Mojang added `LevelChunkSection#hasFluid()` natively).
- **Supporting-Block Fast-Path:** Handles interior full-cube `CollisionGetter#findSupportingBlock` queries in O(1) directly from the chunk section without allocating a full `VoxelShape` block-collision sweep, falling back to vanilla on edges, slabs, stairs, and partial blocks.
- **Entity Collision Skip & Spatial Query Index:** Maintains a structure-of-arrays `AabbGrid` to short-circuit empty `ServerLevel#getEntityCollisions` calls without `@Redirect` on `Entity#collide`. Optional candidate queries for `Level#getEntities` are guarded by a sampled vanilla oracle that automatically disables itself on any mismatch.
- **Idle Block Entity Ticker Gate:** Suspends server tickers for idle furnaces, blast furnaces, smokers, and signs when no work or editor is active, waking them as soon as inventory or editor state changes.
- **Hopper Extract Hints:** Tracks the first non-empty slot on containers so hoppers avoid rescanning leading empty slots every cooldown.
- **Chunk Pregen & Predictive Preloading:** Includes a resumable ring-order world pregenerator (`/nephritis pregen <radius>`) and opt-in velocity-based chunk preloading ahead of moving players (`/nephritis chunkforce on`).

## Benchmarks

Measured on a dedicated server (Intel Core i5-13400F, Java 17, 4 GiB heap, Minecraft 1.20.1, standalone Nephritis with zero JVM arguments and JNI + Rust AVX2 active) over 100-tick windows on two stress-test arenas with ~1,000 zombies chasing a villager on Hard difficulty:

| World | Setup | Avg MSPT | Max Tick | Ticks > 50 ms |
|---|---|---|---|---|
| Open arena (~1,021 entities) | Vanilla | 136.43 ms | 229.16 ms | 100 / 100 |
| Open arena (~1,021 entities) | Nephritis (base JPS + Cramming + ColliderSkip) | 19.59 ms | 25–35 ms | 0 / 600 |
| Open arena (~1,021 entities) | Nephritis (all entity fast-paths ON) | 17.60 ms | 24–30 ms | 0 / 600 |
| Obstacle arena (~1,006 entities) | Nephritis (base JPS + Cramming + ColliderSkip) | 16.92 ms | 25–32 ms | 0 / 600 |
| Obstacle arena (~1,006 entities) | Nephritis (all entity fast-paths ON) | 14.97 ms | 22–28 ms | 0 / 600 |

Single-JVM P-core ABAB measurements show an additional ~2.0 ms/tick (-10.2% to -11.5%) reduction from the Sensing/FastLineOfSight, FluidCheckSkip, and SupportingBlockFastPath engines on top of base Nephritis. With Harium 2.0 (Lithium port) + ModernFix 5.28.9 installed alongside Nephritis in an integrated client world (~930 entities), average tick time dropped from ~56 ms (Harium alone) to 14.7 ms.

## Compatibility

Nephritis detects Lithium and its ports automatically at mixin load time — including **Lithium**, **Harium**, **Radium**, **Canary**, **RoadRunner**, **Plutonium**, **Barium**, and **Cesium** — by mod ID, mixin config name, and class markers.

When any of them is present, Nephritis yields its overlapping hopper, sleeping block-entity, and redstone mixins while keeping its non-overlapping engines (Rust cramming, JPS + GoalField pathfinding, and zero-redirect `ColliderSkip`) active. Works alongside ModernFix with no extra configuration.

Override detection in `config/nephritis-common.toml` (`lithiumCompat = "auto" | "force" | "off"`) or via `-Dnephritis.compat.lithium=auto|force|off`.

## Installation & Configuration

1. Drop the JAR matching your Minecraft version and loader (or the `-universal` JAR) into `mods/`.
2. Start the game or server once to generate `config/nephritis-common.toml`.
3. Edit settings in any of three ways:
   - **In-game GUI:** `Mods -> Nephritis -> Config` on Forge / NeoForge, or via **Mod Menu** on Fabric
   - **Commands (OP level 2+):** `/nephritis status`, `/nephritis preset apply <preset>`, `/nephritis config show|save|reload`
   - **Config file:** `config/nephritis-common.toml`

Full config keys, preset comparisons, and commands are documented in [docs/CONFIG.md](docs/CONFIG.md).

## Building

See [docs/BUILDING.md](docs/BUILDING.md) for JDK, Rust, and Gradle build commands.

## License

Licensed under the MIT License — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for third-party attributions.
