<p align="center">
  <img src="docs/logo.gif" alt="Nephritis" width="180" />
</p>

<h1 align="center">Nephritis</h1>

Nephritis is a server- and client-side performance mod for Minecraft (`1.20.1` through `26.1.2`) targeting Forge, NeoForge, and Fabric from a single Stonecutter codebase.

It focuses on the main-thread hotspots that hit high-entity worlds and busy servers hardest: mob pathfinding, entity cramming, spatial entity collision checks, idle block-entity ticking, and hopper slot scans. No JVM flags are required — the bundled Rust library loads automatically via JNI on startup and falls back to pure Java on unsupported platforms.

## Supported Versions

| Minecraft | Range | Forge / NeoForge | Fabric | Universal JAR |
|---|---|---|---|---|
| 1.20.1 | `1.20–1.20.1` | Forge `47.4+` | Fabric Loader `0.16+` | `nephritis-1.0.0+mc1.20.1-universal.jar` |
| 1.21.1 | `1.21–1.21.1` | NeoForge `21.1+` | Fabric Loader `0.16+` | `nephritis-1.0.0+mc1.21.1-universal.jar` |
| 1.21.4 | `1.21.4` | NeoForge `21.4+` | Fabric Loader `0.16+` | `nephritis-1.0.0+mc1.21.4-universal.jar` |
| 1.21.11 | `1.21.11` | NeoForge `21.11+` | Fabric Loader `0.16+` | `nephritis-1.0.0+mc1.21.11-universal.jar` |
| 26.1.2 | `26.1–26.1.x` | NeoForge `26.1+` | Fabric Loader `0.16+` | `nephritis-1.0.0+mc26.1.2-universal.jar` |

Standalone loader JARs (`-forge`, `-neoforge`, `-fabric`) and merged per-version universal JARs (`-universal`, bundling Fabric + Forge/NeoForge via native Jar-in-Jar) are both produced by the build.

## What It Optimizes

- **Pathfinding (Weighted JPS + Shared Cell Cache + Async GoalField):** Replaces vanilla `PathFinder`'s A* search for walking mobs (`WalkNodeEvaluator`) while delegating block classification and malus pricing back to vanilla so modded blocks and custom mob rules still work. When a crowd chases the same target (including unreachable or caged targets), Nephritis builds a shared reverse shortest-path tree (`GoalField`) off-thread on an immutable snapshot of the shared cell cache, with automatic synchronous fallback if the snapshot is cold or stale. See [docs/PATHFINDING.md](docs/PATHFINDING.md).
- **Entity Cramming (Rust SIMD / JNI):** Batches `LivingEntity#pushEntities` once per server tick per level using a spatial hash grid and an AVX2/NEON-accelerated Rust kernel (loaded via JNI out of the box, optional Nalim bridge, or automatic pure-Java fallback).
- **Entity Collision Skip & Spatial Query Index:** Maintains a structure-of-arrays `AabbGrid` to short-circuit empty `ServerLevel#getEntityCollisions` calls without `@Redirect` on `Entity#collide`. Optional candidate queries for `Level#getEntities` are guarded by a sampled vanilla oracle that automatically disables itself on any mismatch.
- **Idle Block Entity Ticker Gate:** Suspends server tickers for idle furnaces, blast furnaces, smokers, and signs when no work or editor is active, waking them as soon as inventory or editor state changes.
- **Hopper Extract Hints:** Tracks the first non-empty slot on containers so hoppers avoid rescanning leading empty slots every cooldown.
- **Chunk Pregen & Predictive Preloading:** Includes a resumable ring-order world pregenerator (`/nephritis pregen <radius>`) and opt-in velocity-based chunk preloading ahead of moving players (`/nephritis chunkforce on`).

## Benchmarks

Measured on a dedicated server (Intel Core i5-13400F, Java 17, 4 GiB heap, Minecraft 1.20.1, standalone Nephritis with zero JVM arguments and JNI + Rust AVX2 active) over 100-tick windows on two stress-test arenas with ~1,000 zombies chasing a villager on Hard difficulty:

| World | Setup | Avg MSPT | Max Tick | Ticks > 50 ms | Pathfinding / 100t |
|---|---|---|---|---|---|
| Open arena (~1,021 entities) | Vanilla | 136.43 ms | 229.16 ms | 100 / 100 | — |
| Open arena (~1,021 entities) | Nephritis (sync GoalField) | 18.55 ms | 30.85–68.77 ms | 1 / 300 | 428 ms |
| Open arena (~1,021 entities) | Nephritis (async GoalField) | 17.52 ms | 24.64–27.78 ms | 0 / 300 | 189 ms |
| Obstacle arena (~1,006 entities) | Nephritis (async GoalField) | 15.65 ms | 25.11–30.49 ms | 0 / 300 | 152 ms |

With Harium 2.0 (Lithium port) + ModernFix 5.28.9 installed alongside Nephritis in an integrated client world (~930 entities), average tick time dropped from ~56 ms (Harium alone) to 14.7 ms.

## Compatibility

Nephritis detects Lithium and its ports automatically at mixin load time — including **Lithium**, **Harium**, **Radium**, **Canary**, **RoadRunner**, **Plutonium**, **Barium**, and **Cesium** — by mod ID, mixin config name, and class markers.

When any of them is present, Nephritis yields its overlapping hopper, sleeping block-entity, and redstone mixins while keeping its non-overlapping engines (Rust cramming, JPS + GoalField pathfinding, and zero-redirect `ColliderSkip`) active. Works alongside ModernFix with no extra configuration.

Override detection in `config/nephritis-common.toml` (`lithiumCompat = "auto" | "force" | "off"`) or via `-Dnephritis.compat.lithium=auto|force|off`.

## Installation & Configuration

1. Drop the JAR matching your Minecraft version and loader (or the `-universal` JAR) into `mods/`.
2. Start the game or server once to generate `config/nephritis-common.toml`.
3. Edit settings in any of three ways:
   - **In-game GUI (Forge / NeoForge):** `Mods -> Nephritis -> Config`
   - **Commands (OP level 2+):** `/nephritis status`, `/nephritis preset apply <preset>`, `/nephritis config show|save|reload`
   - **Config file:** `config/nephritis-common.toml`

Full config keys, preset comparisons, and commands are documented in [docs/CONFIG.md](docs/CONFIG.md).

## Building

See [docs/BUILDING.md](docs/BUILDING.md) for JDK, Rust, and Gradle build commands.

## License

Licensed under the MIT License — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for third-party attributions.
