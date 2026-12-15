<p align="center">
  <img src="docs/logo.gif" alt="Nephritis" width="180" />
</p>

<h1 align="center">Nephritis</h1>
<p align="center">
  <em><strong>N</strong>ative <strong>E</strong>ntity <strong>P</strong>erformance &amp; <strong>H</strong>ybrid <strong>R</strong>ust <strong>I</strong>ndexing for <strong>T</strong>ick-<strong>I</strong>ntensive <strong>S</strong>ervers</em>
</p>

Nephritis is an entity-focused server- and client-side performance mod for Minecraft (`1.20.1` through `26.1.2`) targeting Forge, NeoForge, and Fabric from a single Stonecutter codebase.

It targets the main-thread entity hotspots that hit mob-heavy worlds and busy servers hardest: mob pathfinding, entity cramming, line-of-sight raycasts, fluid section scans, supporting-block lookups, typed entity queries, item-merge scans, and optional distance-based AI throttling (DAB). No JVM flags are required — the bundled Rust library loads automatically via JNI on startup (Windows x64, Linux x64/ARM64, macOS ARM64) and falls back to pure Java on unsupported platforms.

## Supported Versions

Every release ships a single universal JAR per Minecraft version that works on both Forge/NeoForge and Fabric via native Jar-in-Jar:

| Minecraft | Range | Forge / NeoForge | Fabric | Universal JAR |
|---|---|---|---|---|
| 1.20.1 | `1.20–1.20.1` | Forge `47.4+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.20.1-universal.jar` |
| 1.21.1 | `1.21–1.21.1` | NeoForge `21.1+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.21.1-universal.jar` |
| 1.21.4 | `1.21.4` | NeoForge `21.4+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.21.4-universal.jar` |
| 1.21.5 | `1.21.5` | NeoForge `21.5+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.21.5-universal.jar` |
| 1.21.8 | `1.21.8` | NeoForge `21.8+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.21.8-universal.jar` |
| 1.21.10 | `1.21.10` | NeoForge `21.10+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.21.10-universal.jar` |
| 1.21.11 | `1.21.11` | NeoForge `21.11+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc1.21.11-universal.jar` |
| 26.1.2 | `26.1–26.1.x` | NeoForge `26.1+` | Fabric Loader `0.16+` | `nephritis-1.2.0+mc26.1.2-universal.jar` |

## What It Optimizes

- **Pathfinding (Weighted JPS + Shared Cell Cache + Async GoalField + Distance LOD):** Replaces vanilla `PathFinder`'s A* search for walking mobs (`WalkNodeEvaluator`) while delegating block classification and malus pricing back to vanilla so modded blocks and custom mob rules still work. When a crowd chases the same target (including unreachable or caged targets), Nephritis builds a shared reverse shortest-path tree (`GoalField`) off-thread on an immutable snapshot of the shared cell cache, with automatic synchronous fallback. Optional distance-based node-budget LOD (`Max Perf` preset) scales budgets down for mobs far from players. See [docs/PATHFINDING.md](docs/PATHFINDING.md).
- **Entity Cramming (Rust SIMD / JNI + Tracked Mob List):** Batches `LivingEntity#pushEntities` once per server tick per level using an O(1) tracked mob list, zero-allocation native input packing, and an AVX2/SSE2-accelerated Rust kernel loaded via JNI (with automatic pure-Java fallback).
- **Line-of-Sight Fast DDA & Sensing Cache:** Accelerates `LivingEntity#hasLineOfSight` with an exact zero-allocation DDA raycaster (chunk/section caching, direct `AIR` skip, zero `getFluidState` calls for `Fluid.NONE`) backed by a per-mob `Sensing` cache invalidated on movement or intervening block changes.
- **Per-Section Fluid Check Fast-Skip (`1.20.1`–`1.21.11`):** Tracks a lazy fluid block count per `LevelChunkSection` so `Entity#updateFluidHeightAndDoFluidPushing` skips block-by-block scans whenever overlapping sections contain zero fluid blocks (automatically disabled on `26.1+`, where Mojang added `LevelChunkSection#hasFluid()` natively).
- **Supporting-Block Fast-Path:** Handles interior full-cube `CollisionGetter#findSupportingBlock` queries in O(1) directly from the chunk section without a full `VoxelShape` sweep, falling back to vanilla on edges, slabs, stairs, and partial blocks.
- **Spatial Entity Index, Empty Typed-Query Fast-Skip & ColliderSkip:** Maintains a structure-of-arrays `AabbGrid` (Rust SIMD accelerated) to short-circuit empty `ServerLevel#getEntityCollisions` calls without `@Redirect` and O(1)-skip empty typed `Level#getEntities` / `getEntitiesOfClass` scans (`NearestAttackableTargetGoal`, hopper pickups, XP orb checks) even when full candidate replacement is off.
- **Item Merge Fast-Skip:** Short-circuits `ItemEntity#mergeWithNeighbours` with zero allocations whenever `AabbGrid` proves no other `ItemEntity` is within 0.5 blocks.
- **Dynamic AI Activation (DAB, opt-in):** Throttles `Mob#serverAiStep()` (`GoalSelector` & `Brain`) for mobs far from players on a quadratic distance curve (`Max Perf` preset or `/nephritis dab on`), preserving `noActionTime` despawn rules and never throttling bosses, leashed/riding mobs, or mobs in combat (`hurtTime > 0`).
- **Idle Block Entity Ticker Gate & Hopper Extract Hints:** Suspends server tickers for idle furnaces/signs and tracks the first non-empty container slot for hoppers (automatically yielded when a Lithium port is installed).

## Benchmarks

Measured on a dedicated server (Intel Core i5-13400F P-core pinned, Java 17, 4 GiB heap, Minecraft 1.20.1, standalone Nephritis with zero JVM arguments and pure JNI + Rust AVX2 active) on two 1,000-mob stress arenas on Hard difficulty:

| World | Setup | Avg MSPT | Ticks > 50 ms |
|---|---|---:|---:|
| Open arena (~1,021 entities) | Vanilla | 136.43 ms | 100 / 100 |
| Open arena (~1,021 entities) | Nephritis (`Balanced`, vanilla AI rate) | **15.08 ms** | 0 / 300 |
| Open arena (~1,021 entities) | Nephritis (`Max Perf` + DAB) | **10.55 ms** | 0 / 300 |
| Obstacle arena (~1,006 entities) | Nephritis (`Balanced`, vanilla AI rate) | **13.47 ms** | 0 / 300 |
| Obstacle arena (~1,006 entities) | Nephritis (`Max Perf` + DAB) | **10.52 ms** | 0 / 300 |

With Harium 2.0 (Lithium port) + ModernFix 5.28.9 installed alongside Nephritis in an integrated client world (~930 entities), average tick time dropped from ~56 ms (Harium alone) to 14.7 ms (prior to the latest entity fast-paths).

## Compatibility

Nephritis detects Lithium and its ports automatically at mixin load time — including **Lithium**, **Harium**, **Radium**, **Canary**, **RoadRunner**, **Plutonium**, **Barium**, and **Cesium** — by mod ID, mixin config name, and class markers.

When any of them is present, Nephritis yields its overlapping hopper and sleeping block-entity mixins while keeping its non-overlapping entity engines active. Works alongside ModernFix with no extra configuration.

Override detection in `config/nephritis-common.toml` (`lithiumCompat = "auto" | "force" | "off"`) or via `-Dnephritis.compat.lithium=auto|force|off`.

## Installation & Configuration

1. Drop the `-universal.jar` matching your Minecraft version into `mods/` (works on Forge, NeoForge, and Fabric).
2. Start the game or server once to generate `config/nephritis-common.toml`.
3. Edit settings in any of three ways:
   - **In-game GUI:** `Mods -> Nephritis -> Config` on Forge / NeoForge, or via **Mod Menu** on Fabric
   - **Commands (OP level 2+):** `/nephritis status`, `/nephritis preset apply <preset>`, `/nephritis config show|save|reload`
   - **Config file:** `config/nephritis-common.toml`

Full config keys, preset comparisons, and commands are documented in [docs/CONFIG.md](docs/CONFIG.md).

## Building

See [docs/BUILDING.md](docs/BUILDING.md) for JDK, Rust, and Gradle build commands.

## Credits

- **wiyuka** — author of [Accelerated Recoiling](https://www.curseforge.com/minecraft/mc-mods/accelerated-recoiling)
- **VoiceLessQ** — author of [Ferrite](https://www.curseforge.com/minecraft/mc-mods/ferrite)

## License

Licensed under the **GNU General Public License v3.0 (GPL-3.0-only)** — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for third-party attributions.
