<p align="center">
  <img src="docs/logo.gif" alt="Nephritis" width="180" />
</p>

<h1 align="center">Nephritis</h1>
<p align="center">
  <em><strong>N</strong>ative <strong>E</strong>ntity <strong>P</strong>erformance &amp; <strong>H</strong>ybrid <strong>R</strong>ust <strong>I</strong>ndexing for <strong>T</strong>ick-<strong>I</strong>ntensive <strong>S</strong>ervers</em>
</p>

Nephritis is an entity-focused server- and client-side performance mod for Minecraft (`1.20.1` through `26.1.2`) targeting Forge, NeoForge, and Fabric from a single Stonecutter codebase.

Its entity module targets mob pathfinding, entity cramming, line-of-sight raycasts, fluid section scans, supporting-block lookups, typed entity queries, item-merge scans and optional distance-based AI throttling (DAB). The original entity library loads via JNI on Windows x64, Linux x64/ARM64 and macOS ARM64 with a Java fallback. It is independent of the network library.

## Networking

This branch adds a network module with independent [settings](docs/NETWORK.md) and
`/nephritis network [status|reset]` live diagnostics. The default wire format works with
vanilla peers, adds a 3-Tier `BitsetSoA` entity tracker (`bitsetTracking=true`,
4.8×–15.5× single-thread tracking speedup with 100% vanilla visibility parity and
auto-yield to Moonrise/VMP/ServerCore), generalized deferred Netty wakeups, lazy tick-phase
flush holds (including `PacketProcessor` client-packet batches on `1.21.10+`), and server-side
`ParticleStatus` filtering (`1.21.4+`), plus opt-in chunk block coalescing, particle
backpressure shedding, crowded-mob velocity/push pacing, and adaptive Netty thread scaling.
On Java 22 or newer, the optional Rust library uses Panama for large buffers and packet groups
(including Zstd/LZ4 small-packet batches on negotiated peer connections). By default the server
preserves Minecraft's entity update rates and strict packet ordering, and automatically yields
to Krypton, VeloNet, NEB, PulseNet, and ViaFabric. See the [current tick measurements](docs/NETWORK_TICKS.md),
[Pulse / PulseNet 26.1.2 comparison & feature benchmarks](docs/NETWORK_PULSE.md),
[earlier benchmarks](docs/NETWORK_BENCHMARKS.md) and [build instructions](docs/BUILDING.md).
[Установка и настройка сети](docs/NETWORK_RU.md).

## Supported Versions

Every release ships a single universal JAR per Minecraft version that works on both Forge/NeoForge and Fabric via native Jar-in-Jar:

| Minecraft | Range | Forge / NeoForge | Fabric | Universal JAR |
|---|---|---|---|---|
| 1.20.1 | `1.20–1.20.1` | Forge `47.4+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.20.1-universal.jar` |
| 1.21.1 | `1.21–1.21.1` | NeoForge `21.1+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.21.1-universal.jar` |
| 1.21.4 | `1.21.4` | NeoForge `21.4+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.21.4-universal.jar` |
| 1.21.5 | `1.21.5` | NeoForge `21.5+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.21.5-universal.jar` |
| 1.21.8 | `1.21.8` | NeoForge `21.8+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.21.8-universal.jar` |
| 1.21.10 | `1.21.10` | NeoForge `21.10+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.21.10-universal.jar` |
| 1.21.11 | `1.21.11` | NeoForge `21.11+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc1.21.11-universal.jar` |
| 26.1.2 | `26.1–26.1.x` | NeoForge `26.1+` | Fabric Loader `0.16+` | `nephritis-1.3.0+mc26.1.2-universal.jar` |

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

On Minecraft `1.21.1` NeoForge (dedicated server, i5-13400F P-core pinned, Java 21, 4 GiB heap, ~2,023 husks chasing 5 villagers, Hard difficulty):

| Setup | Avg MSPT (`Balanced`) | Avg MSPT (`Max Perf` + DAB) |
|---|---:|---:|
| Vanilla | 266.6 ms | — |
| Lithium `0.15.4` | 226.6 ms | — |
| Moonrise `0.1.0-beta.15` | 216.2 ms | — |
| Async `0.2.0-alpha` | 60.8 ms | — |
| Nephritis `1.3.0` | **24.87 ms** | **16.68 ms** |
| Nephritis `1.3.0` + Skein `1.2.0` | **21.37 ms** | **12.86 ms** |
| Nephritis `1.3.0` + Async `0.2.0-alpha` + Lithium `0.15.4` | **11.24 ms** | **5.33 ms** |

## Compatibility

Nephritis automatically detects overlapping optimization, physics, and entity-threading mods at mixin load time and yields only the conflicting hooks while keeping its remaining engines active (visible in `/nephritis status`):

| Mod(s) | Automatic Behavior |
|---|---|
| **Lithium**, **Harium**, **Radium**, **Canary**, **RoadRunner**, **Plutonium**, **Barium**, **Cesium** | Yields overlapping hopper and sleeping block-entity mixins; keeps Cramming, JPS Pathfinding, EntityQuery, and ColliderSkip active. |
| **Async** | Enables thread-safe JPS pathfinding, runs batched Rust cramming once pre-tick on the main thread, and yields `LevelEntityQueryMixin` / `EntitySpatialIndexMovementMixin`. |
| **Skein** | Enables thread-safe JPS pathfinding, runs pre-tick cramming, and guards `EntityQueryIndex` with automatic fallback on off-thread entity mutations (keeps the index active when single-threaded). |
| **Generator Accelerator 2** | Yields `LevelChunkSectionFluidMixin` so GA2's `sectionWrite` / `sectionWrites` hooks stay enabled; `FluidCheckSkip` falls back to vanilla `LevelChunkSection#maybeHas`. |
| **Moonrise** | Yields `LevelEntityQueryMixin` (NeoForge verified; on Fabric `1.21.1`, `Moonrise 0.1.0-beta.15` conflicts with `Fabric API 0.116.19` in `ChunkHolderMixin`, unrelated to Nephritis). |
| **Accelerated Recoiling** | Automatically defers entity cramming to avoid duplicate work (can be overridden by re-enabling cramming manually). |
| **Get It Together, Drops!** | Yields `ItemEntityMergeMixin` so extended merge radii continue to work. |
| **Sable**, **Valkyrien Skies**, **Create Aeronautics** | Yields fluid check skip mixins for sub-level physics compatibility. |
| **Ad Astra** | Falls back to vanilla entity queries whenever an Ad Astra multipart entity overlaps the query box. |

Override Lithium-family detection in `config/nephritis-common.toml` (`lithiumCompat = "auto" | "force" | "off"`) or via `-Dnephritis.compat.lithium=auto|force|off`.

**Also verified alongside Nephritis (no extra config required):** ModernFix, FerriteCore, C2ME, VMP, ForgeRust, ScalableLux, Noisium / NoisiumForked, ServerCore, AI Improvements, Clumps, Alternate Current, Krypton FNP, Let Me Despawn, Does It Tick, Mobtimizations, Saturn, Redirected, Neruina, Packet Fixer, FastFurnace, FastSuite, FastWorkbench, and spark.

### Tested Modpacks

| Modpack | Version | Loader / MC | Server Mods | Status |
|---|---|---|---:|---|
| **All the Mods 10 (ATM10)** | `8.7` | NeoForge `1.21.1` | 468 | Verified (`v1.3.0`): booted in `103.9 s`, `7.3 ms` avg tick with test mobs, `0` Nephritis errors (`Get It Together, Drops!` auto-yielded, `Ad Astra` multipart guarded). |
| **Cobblemon Official** | `1.8.4` | Fabric & NeoForge `1.21.1` | 29 | Verified: clean boot & ticking alongside Lithium (`0` Nephritis errors). |
| **Vanilla Perfected** | `1.0.0` | Fabric `1.21.1` | 49 | Verified: clean boot & ticking alongside C2ME + Lithium (`0` Nephritis errors). |
| **Create+** | `6.0.0-alpha-f` | NeoForge `1.21.1` | 100 | Verified: clean boot & ticking alongside Create Aeronautics, Sable, Lithium, C2ME, and Sinytra Connector (after removing unflagged client-only `statuseffectbars`). |
| **Better MC [BMC5]** | `v31` | NeoForge `1.21.1` | 225 | Verified: clean boot with Lithium compat (after removing unflagged client-only `distraction_free_recipes`). |
| **Zombie Invade 100 Days** | `2.3-Fix` | Forge `1.20.1` | 105 | Verified: clean boot & ticking (after removing 4 unflagged client-only mods). |
| **Better MC [BMC4]** | `v59` | Forge `1.20.1` | 284 | Mixins, JNI, and Radium auto-yield verified (`0` Nephritis errors); the `.mrpack` stopped in `onCommonSetup` due to an unrelated unflagged client-only `ParticleEffects` mod. |

*ATM10 `8.7` was verified directly on `v1.3.0`; the other modpacks were verified in live server runs on `v1.2.0` (`v1.3.0` adds the automatic compatibility guards above).*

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
- **Pulse-MC** — authors of [Pulse](https://github.com/Pulse-MC/Pulse) (GPL-3.0; `BlockCoalescer` adapted from `PulseBuffer.java`)

## License

Licensed under the **GNU General Public License v3.0 (GPL-3.0-only)** — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for third-party attributions.
