<p align="center">
  <img src="docs/logo.gif" alt="Nephritis" width="180" />
</p>

<h1 align="center">Nephritis</h1>
<p align="center">
  <em><strong>N</strong>ative <strong>E</strong>ntity <strong>P</strong>erformance &amp; <strong>H</strong>ybrid <strong>R</strong>ust <strong>I</strong>ndexing for <strong>T</strong>ick-<strong>I</strong>ntensive <strong>S</strong>ervers</em>
</p>

Nephritis is an entity and network performance mod for Minecraft (`1.20.1` through `26.1.2`) targeting Forge, NeoForge, and Fabric from a single Stonecutter codebase.

Its entity module accelerates mob pathfinding, entity cramming, line-of-sight raycasts, fluid section scans, supporting-block lookups, cube collisions, typed entity queries, item-merge scans, and optional distance-based AI throttling (DAB), backed by a JNI Rust SIMD library on Windows x64, Linux x64/ARM64, and macOS ARM64 with a pure-Java fallback. Its independent network module accelerates entity visibility tracking (`BitsetSoA 3-Tier`), Netty flush/wakeup batching, chunk serialization, and native Rust JNI compression/codecs across Java 17, 21, and 25 while remaining 100% compatible with unmodified vanilla clients by default.

## Networking & Entity Tracking

Nephritis ships a full server- and client-side network module with independent [settings](docs/NETWORK.md) (`config/nephritis-network.properties`) and live `/nephritis network [status|reset]` diagnostics:

- **Vanilla-compatible by default (`codec=vanilla`):** Requires no client mod for servers, preserves Minecraft's packet ordering and entity update cadence, and adds **3-Tier `BitsetSoA` entity tracking** (`bitsetTracking=true`), packed VarInt/VarLong and bulk long-array chunk writes (`packedLongs=true`), generalized server-thread `lazyExecute` wakeups (`deferWakeups=true`, `1.21+`), lazy tick-phase flush holds (`phaseFlush=true`, covering `beforeTick`, `afterTick`, `pollTask`, and `1.21.10+` `PacketProcessor.processQueuedPackets()`), buffer-based zlib / native Rust JNI libdeflate (`Java 17/21/25`), and server-side `ParticleStatus` filtering (`particleFilter=true`, `1.21.4+`).
- **Optional direct-link codecs (`codec=zstd` / `codec=lz4`):** When both server and client run Nephritis with the bundled JNI network library (`Java 17/21/25`), connections negotiate `nephritis:frames_v1` for ordered multi-packet Zstd/LZ4 frames (including `SMALL` gameplay-packet batching, reversible short entity columns, and optional exact `chunkCache=true`).
- **Optional server traffic controls (off by default):** Chunk-level block-update coalescing (`coalesceBlockUpdates`, adapted under GPL-3.0 from Pulse), slow-link particle backpressure shedding (`particleBackpressure`), crowded-mob velocity/push pacing (`thinMobVelocity`, `pacePushedMobs`), and adaptive Netty event-loop thread scaling with `LeastLoadedChooser` (`networkThreadPerPlayer`).

Detailed guides & audit reports: [Network Reference (EN)](docs/NETWORK.md) · [Установка и настройка сети (RU)](docs/NETWORK_RU.md) · [12-Study MSPT Audit (1.21.1 / DSIW)](docs/NETWORK_TICKS.md) · [26.1.2 vs PulseNet, Feature Stress & BitsetSoA](docs/NETWORK_PULSE.md) · [Earlier Benchmarks](docs/NETWORK_BENCHMARKS.md) · [Building](docs/BUILDING.md).

## Supported Versions

Every release ships a single universal JAR per Minecraft version that works on both Forge/NeoForge and Fabric via native Jar-in-Jar:

| Minecraft | Range | Forge / NeoForge | Fabric | Universal JAR |
|---|---|---|---|---|
| 1.20.1 | `1.20–1.20.1` | Forge `47.4+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.20.1-universal.jar` |
| 1.21.1 | `1.21–1.21.1` | NeoForge `21.1+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.21.1-universal.jar` |
| 1.21.4 | `1.21.4` | NeoForge `21.4+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.21.4-universal.jar` |
| 1.21.5 | `1.21.5` | NeoForge `21.5+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.21.5-universal.jar` |
| 1.21.8 | `1.21.8` | NeoForge `21.8+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.21.8-universal.jar` |
| 1.21.10 | `1.21.10` | NeoForge `21.10+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.21.10-universal.jar` |
| 1.21.11 | `1.21.11` | NeoForge `21.11+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc1.21.11-universal.jar` |
| 26.1.2 | `26.1–26.1.x` | NeoForge `26.1+` | Fabric Loader `0.16+` | `nephritis-1.5.0+mc26.1.2-universal.jar` |

## What It Optimizes

- **Pathfinding (Weighted JPS + Shared Cell Cache + Async GoalField + Distance LOD):** Replaces vanilla `PathFinder`'s A* search for walking mobs (`WalkNodeEvaluator`) while delegating block classification and malus pricing back to vanilla so modded blocks and custom mob rules still work. When a crowd chases the same target (including unreachable or caged targets), Nephritis builds a shared reverse shortest-path tree (`GoalField`) off-thread on an immutable snapshot of the shared cell cache, with automatic synchronous fallback. Optional distance-based node-budget LOD (`Max Perf` preset) scales budgets down for mobs far from players. See [docs/PATHFINDING.md](docs/PATHFINDING.md).
- **Entity Cramming (Rust SIMD / JNI + Tracked Mob List):** Batches `LivingEntity#pushEntities` once per server tick per level using an O(1) tracked mob list, zero-allocation native input packing, and an AVX2/SSE2-accelerated Rust kernel loaded via JNI (with automatic pure-Java fallback).
- **Line-of-Sight Fast DDA & Sensing Cache:** Accelerates `LivingEntity#hasLineOfSight` with an exact zero-allocation DDA raycaster (chunk/section caching, direct `AIR` skip, zero `getFluidState` calls for `Fluid.NONE`) backed by a per-mob `Sensing` cache invalidated on movement or intervening block changes.
- **Per-Section Fluid Check Fast-Skip (`1.20.1`–`1.21.11`):** Tracks a lazy fluid block count per `LevelChunkSection` so `Entity#updateFluidHeightAndDoFluidPushing` skips block-by-block scans whenever overlapping sections contain zero fluid blocks (automatically disabled on `26.1+`, where Mojang added `LevelChunkSection#hasFluid()` natively).
- **Supporting-Block Fast-Path:** Handles interior full-cube `CollisionGetter#findSupportingBlock` queries in O(1) directly from the chunk section without a full `VoxelShape` sweep, falling back to vanilla on edges, slabs, stairs, and partial blocks.
- **Cube-Collision Fast-Path:** Accelerates `Entity#collide` for mobs moving over simple full-cube blocks (`Block`, grass/podzol/mycelium, sand, gravel, ice, magma, `RotatedPillarBlock`, `DropExperienceBlock`) using a `ThreadLocal` primitive `int[]` solver with zero `AABB`/`VoxelShape` allocations, a single-section fast-path, local overhang fringe checks, and deferred `getEntityCollisions` over the clipped sweep (no `@Redirect`, thread-safe with `Async`/`Skein`, keeps O(1) `SupportingBlockFastPath` intact; falls back on step-up, non-cube blocks, and near world borders).
- **Spatial Entity Index, Empty Typed-Query Fast-Skip & ColliderSkip:** Maintains a structure-of-arrays `AabbGrid` (Rust SIMD accelerated) to short-circuit empty `ServerLevel#getEntityCollisions` calls without `@Redirect` and O(1)-skip empty typed `Level#getEntities` / `getEntitiesOfClass` scans (`NearestAttackableTargetGoal`, hopper pickups, XP orb checks) even when full candidate replacement is off.
- **Item Merge Fast-Skip:** Short-circuits `ItemEntity#mergeWithNeighbours` with zero allocations whenever `AabbGrid` proves no other `ItemEntity` is within 0.5 blocks.
- **Dynamic AI Activation (DAB, opt-in):** Throttles `Mob#serverAiStep()` (`GoalSelector` & `Brain`) for mobs far from players on a quadratic distance curve (`Max Perf` preset or `/nephritis dab on`), preserving `noActionTime` despawn rules and never throttling bosses, leashed/riding mobs, or mobs in combat (`hurtTime > 0`).
- **Idle Block Entity Ticker Gate & Hopper Extract Hints:** Suspends server tickers for idle furnaces/signs and tracks the first non-empty container slot for hoppers (automatically yielded when a Lithium port is installed).
- **3-Tier `BitsetSoA` Entity Tracking (`bitsetTracking=true`):** Replaces vanilla $O(E \times P)$ `ChunkMap` visibility scans (`move`, `tick`, `addEntity`, `removeEntity`) with a pure-Java 3-tier spatial index (`r=5`, `r=9`, `r=vd+1`), dynamically sized `long[]` bitsets scaling past 512 players (`free_list` reuse), `AND-NOT` bulk despawns, `TZCNT` dirty-filtered candidate loops, `spectatorMask`, and `PlayerChunkSender` sent/drop hooks (`1.21+`), preserving 100% vanilla visibility parity.
- **Netty Pipeline, Wakeups, Compression & Traffic Controls:** Packed VarInt/VarLong & bulk long-array chunk writes (`packedLongs`), generalized server-thread `lazyExecute` wakeups (`deferWakeups`), lazy tick-phase flush holds (`phaseFlush`, including `1.21.10+` `PacketProcessor` batches), native Rust JNI libdeflate / negotiated Zstd & LZ4 frames (`SMALL` packet batching + exact `chunkCache`), server-side `ParticleStatus` filtering (`1.21.4+`), and opt-in block-update coalescing, backpressure particle shedding, crowded-mob velocity/push pacing, and `LeastLoadedChooser` Netty event loops.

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

On Minecraft `1.21.1` NeoForge `21.1.268` (dedicated server, i5-13400F P-core pinned, Java 21, 4 GiB heap, `2000_husk` stress world — 1,935 husks chasing 5 villagers, Hard difficulty):

| Setup | Avg MSPT (`Balanced`) | Avg MSPT (`Max Perf` + DAB) |
|---|---:|---:|
| Vanilla | 260.2 ms | — |
| Lithium `0.15.4` *(prior run, same world)* | 226.6 ms | — |
| Moonrise `0.1.0-beta.15` *(prior run, same world)* | 216.2 ms | — |
| Async `0.2.0-alpha` *(prior run, same world)* | 60.8 ms | — |
| Nephritis `1.2.0` | 21.7 ms | 15.4 ms |
| Nephritis `1.3.0` | 22.3 ms | 15.1 ms |
| Nephritis `1.4.0` | 20.0 ms | 11.9 ms |
| **Nephritis `1.5.0`** *(with `BitsetSoA` + Network active)* | **20.3 ms** | **13.0 ms** |
| **Nephritis `1.5.0` + Lithium** | **15.9 ms** | **10.6 ms** |
| **Nephritis `1.5.0` + Krypton FNP** *(surgical compat)* | **18.5 ms** | — |
| **Nephritis `1.5.0` + ServerCore** *(full coexistence)* | **18.1 ms** | — |
| **Nephritis `1.5.0` + Moonrise** *(surgical compat)* | **15.3 ms** | — |
| **Nephritis `1.5.0` + 12-mod optimization stack** *(Lithium, Krypton FNP, ServerCore, ModernFix, FerriteCore, PacketFixer, C2ME, ScalableLux, Noisium, Clumps, GITD)* | **15.4 ms** | **11.1 ms** |
| **Nephritis `1.5.0` + Async + Lithium** | **9.9 ms** | **3.6 ms** |

Same-JVM interleaved isolation on the same `2,000-husk` world (`1.21.1` NeoForge `21.1.268`, `Balanced`, 900–1,000 ticks per mode) for `CubeCollisionFastPath`:

| Setup | `CubeCollision` OFF (`v1.3.0`) | `CubeCollision` ON (`v1.4.0`) | Delta |
|---|---:|---:|---:|
| Nephritis solo | 27.33 ms | **23.50 ms** | **-3.83 ms (-14.0%)** |
| Nephritis + Lithium `0.15.4` | 21.40 ms | **19.27 ms** | **-2.13 ms (-9.9%)** |

### Network & Entity Tracking Benchmarks

**12-Study Paired MSPT Audit (`1.21.1`, Williams-balanced fresh JVMs, 12 clients, see [docs/NETWORK_TICKS.md](docs/NETWORK_TICKS.md)):**

| Study | Setup | MSPT Change (Median / Paired) | Blocks Lower | Server CPU | Heap Alloc | Netty Flushes |
|---|---|---:|---:|---:|---:|---:|
| Fabric `1.21.1` (Java 25, 24 blocks) | `neph` vs `off` | **−4.98%** / **−5.79%** | 22 / 24 | **−46.3%** | **−57.6%** | **−35.0%** |
| NeoForge `1.21.1` (Java 25, 12 blocks) | `neoneph` vs `neooff` | **−7.68%** / **−6.07%** | 11 / 12 | **−46.4%** | **−57.3%** | **−35.1%** |
| Fabric `1.21.1` Portable (Java 21, 12 blocks) | `neph` vs `off` | **−8.58%** / **−8.69%** | 12 / 12 | **−32.9%** | **−56.6%** | **−35.0%** |

**Fabric `26.1.2` Head-to-Head vs `PulseNet 1.1.0` (8 Williams-balanced blocks, 32 fresh JVMs, 8 `ParticleStatus.ALL` clients, see [docs/NETWORK_PULSE.md](docs/NETWORK_PULSE.md)):**

| Profile | MSPT | p95 | CPU Cores | Alloc MB/s | Wire MB | Flushes |
|---|---:|---:|---:|---:|---:|---:|
| `vanilla` (Fabric API) | 1.347 ms | 3.671 ms | 0.191 | 43.78 | 5.41 | 41,884 |
| `pulsenet` (`1.1.0+26.1-BETA`) | 1.331 ms | 3.646 ms | 0.190 | 43.70 | 5.41 | 28,588 (−31.7%, 8/8) |
| `nephritis` (`codec=vanilla`) | **1.294 ms** | **3.572 ms** | **0.179** | **29.08** | 5.41 | **11,372 (−72.8% vs vanilla, −60.2% vs PulseNet, 8/8)** |
| `nephritis_zstd` (`zstd` + `chunkCache`) | **1.293 ms** | **3.551 ms** | **0.159** | **26.23** | **2.38** | **11,428 (−60.0% flushes, −18.4% CPU, −39.6% alloc, −55.9% wire vs PulseNet, 8/8)** |

**3-Tier `BitsetSoA` Entity Tracker ([BitsetTrackerBench.java](bench/network/test/BitsetTrackerBench.java), Java 25 single-thread, 0 / 1,783,040 oracle mismatches; live Fabric `1.21.1` & `26.1.2` oracle `totalMismatches=0` and 100% SHA-256 parity):**

| Scale (`VD=10`) | Vanilla $O(E \times P)$ | `BitsetSoA 3-Tier` | Speedup |
|---|---:|---:|---:|
| 32 players, 1,032 entities | 544.4 µs/tick | **113.4 µs/tick** | **4.80×** |
| 64 players, 2,064 entities | 1,082.5 µs/tick | **91.5 µs/tick** | **11.83×** |
| 128 players, 4,128 entities | 7,860.5 µs/tick | **656.4 µs/tick** | **11.98×** |
| 256 players, 4,256 entities | 118,392.3 µs/tick | **7,656.6 µs/tick** | **15.46×** |

## Compatibility

Nephritis automatically detects overlapping optimization, physics, and entity-threading mods at mixin load time and yields only the conflicting hooks while keeping its remaining engines active (visible in `/nephritis status`):

| Mod(s) | Automatic Behavior |
|---|---|
| **Lithium**, **Harium**, **Radium**, **Canary**, **RoadRunner**, **Plutonium**, **Barium**, **Cesium** | Yields overlapping hopper and sleeping block-entity mixins; keeps Cramming, JPS Pathfinding, EntityQuery, and ColliderSkip active. |
| **Async** | Enables thread-safe JPS pathfinding, runs batched Rust cramming once pre-tick on the main thread, and yields `LevelEntityQueryMixin`, `EntitySpatialIndexMovementMixin`, `tracking`, and `bitsetTracking` (keeps Netty flush/compression/serialization active). |
| **Skein** | Enables thread-safe JPS pathfinding, runs pre-tick cramming, guards `EntityQueryIndex` with automatic fallback on off-thread entity mutations, and yields `tracking`/`bitsetTracking` (keeps Netty flush/compression/serialization active). |
| **Generator Accelerator 2** | Yields `LevelChunkSectionFluidMixin` so GA2's `sectionWrite` / `sectionWrites` hooks stay enabled; `FluidCheckSkip` falls back to vanilla `LevelChunkSection#maybeHas`. |
| **Moonrise** | Yields `LevelEntityQueryMixin`, `tracking`, and `bitsetTracking` (NeoForge verified; on Fabric `1.21.1`, `Moonrise 0.1.0-beta.15` conflicts with `Fabric API 0.116.19` in `ChunkHolderMixin`, unrelated to Nephritis). |
| **VMP** | Surgically yields `tracking`/`bitsetTracking`, `deferWakeups`, and `networkThreads` (`EventLoopMixin`); keeps `phaseFlush`, `serialization`/`packedLongs`, `compression`/`nativeZlib`, `particleFilter`, and all entity engines active. |
| **Krypton**, **Krypton FNP**, **Krypton Hybrid**, **VeloNet**, **NotEnoughBandwidth (`nebw`)**, **ViaFabric/ViaForge** | Surgically yields only overlapping pipeline codecs (`Compression`/`Cipher`/`codec`/`batching`) and `VarInt`/`VarLong` (plus `flush` for Krypton Hybrid/VeloNet); keeps **`BitsetSoA` tracking**, **`packedLongs`**, **`deferWakeups`**, **`phaseFlush`**, **`particleFilter`**, and all entity engines active. |
| **PulseNet** | Surgically yields `flush`/`deferWakeups`/`phaseFlush`, `particleFilter`, `mobTraffic`, `networkThreads`, and `batching`; keeps **`BitsetSoA` tracking**, **`serialization`/`packedLongs`**, **`compression`/`nativeZlib`**, and all entity engines active. |
| **ServerCore**, **Connectivity**, **Packet Fixer** | Full coexistence — zero network or entity hooks disabled (`BitsetSoA`, `phaseFlush`, `deferWakeups`, `nativeZlib`, and all entity engines stay active). |
| **Accelerated Recoiling** | Automatically defers entity cramming to avoid duplicate work (can be overridden by re-enabling cramming manually). |
| **Get It Together, Drops!** | Yields `ItemEntityMergeMixin` so extended merge radii continue to work. |
| **Sable**, **Valkyrien Skies**, **Create Aeronautics** | Yields fluid check skip, cube collision, and `tracking`/`bitsetTracking` mixins for sub-level physics compatibility. |
| **SectionFlow** | Yields `EntityCubeCollisionMixin` to avoid duplicating the full-cube collision solver. |
| **Ad Astra** | Falls back to vanilla entity queries whenever an Ad Astra multipart entity overlaps the query box. |

Override Lithium-family detection in `config/nephritis-common.toml` (`lithiumCompat = "auto" | "force" | "off"`) or via `-Dnephritis.compat.lithium=auto|force|off`.

**Also verified alongside Nephritis (no extra config required):** ModernFix, FerriteCore, C2ME, ForgeRust, ScalableLux, Noisium / NoisiumForked, AI Improvements, Clumps, Alternate Current, Let Me Despawn, Does It Tick, Mobtimizations, Saturn, Redirected, Neruina, FastFurnace, FastSuite, FastWorkbench, and spark.

### Tested Modpacks

| Modpack | Version | Loader / MC | Server Mods | Status |
|---|---|---|---:|---|
| **All the Mods 10 (ATM10)** | `8.7` | NeoForge `1.21.1` | 468 | Verified (`v1.3.0`): booted in `103.9 s`, `7.3 ms` avg tick with test mobs, `0` Nephritis errors (`Get It Together, Drops!` auto-yielded, `Ad Astra` multipart guarded). |
| **Create+** | `6.0.0-alpha-f` | NeoForge `1.21.1` | 106 | Verified (`v1.5.0`): booted in `30.5 s`, `2.3 ms` avg tick, `0` errors alongside Create, Create Aeronautics, Sable (surgical yield), Lithium, C2ME, and Sinytra Connector (after removing unflagged client-only `statuseffectbars`). |
| **Vanilla Perfected** | `1.0.0` | Fabric `1.21.1` (`0.18.4`) | 86 | Verified (`v1.5.0`): booted in `38.2 s`, `1.2 ms` avg tick, `0` errors alongside Lithium, C2ME, and VMP (surgical yield; `phaseFlush`, compression, serialization, and entity engines active). |
| **Cobblemon Official** | `1.8.4` | Fabric `1.21.1` (`0.20.1`) | 35 | Verified (`v1.5.0`): booted in `53.8 s`, `1.1 ms` avg tick, `0` errors alongside Cobblemon, Lithium, and Krypton (surgical yield; `BitsetSoA`, `deferWakeups`, `phaseFlush`, `packedLongs`, and entity engines active). |
| **Better MC [BMC5]** | `v31` | NeoForge `1.21.1` | 225 | Verified (`v1.2.0`): clean boot with Lithium compat (after removing unflagged client-only `distraction_free_recipes`). |
| **Zombie Invade 100 Days** | `2.3-Fix` | Forge `1.20.1` | 105 | Verified (`v1.2.0`): clean boot & ticking (after removing 4 unflagged client-only mods). |
| **Better MC [BMC4]** | `v59` | Forge `1.20.1` | 284 | Mixins, JNI, and Radium auto-yield verified (`0` Nephritis errors); the `.mrpack` stopped in `onCommonSetup` due to an unrelated unflagged client-only `ParticleEffects` mod. |

*`Create+`, `Vanilla Perfected`, and `Cobblemon Official` were verified directly on `v1.5.0` alongside live 12-mod NeoForge and 10-mod Fabric optimization stacks (Fabric Loader `0.16.10`, `0.18.4`, and `0.20.1` tested with live clients and zero tracker oracle mismatches).*

## Installation & Configuration

1. Drop the `-universal.jar` matching your Minecraft version into `mods/` (works on Forge, NeoForge, and Fabric).
2. Start the game or server once to generate `config/nephritis-common.toml` (entity settings) and `config/nephritis-network.properties` (network settings).
3. Native Rust JNI compression codecs (`libdeflate`, `Zstd`, `LZ4`, `AES-128/CFB8`) work out of the box on Java 17, 21, and 25 (with automatic pure-Java fallback). On Java 24+, you can optionally pass `--enable-native-access=ALL-UNNAMED` to suppress the JVM's restricted-JNI startup warning.
4. Edit settings in any of three ways:
   - **In-game GUI:** `Mods -> Nephritis -> Config` on Forge / NeoForge, or via **Mod Menu** on Fabric
   - **Commands (OP level 2+):** `/nephritis status`, `/nephritis network [status|reset]`, `/nephritis preset apply <preset>`, `/nephritis config show|save|reload`
   - **Config files:** `config/nephritis-common.toml` (live reload) and `config/nephritis-network.properties` (restart-scoped, overridable via `-Dnephritis.network.<key>=<value>`)

Full config keys, preset comparisons, and commands are documented in [docs/CONFIG.md](docs/CONFIG.md) and [docs/NETWORK.md](docs/NETWORK.md).

## Building

See [docs/BUILDING.md](docs/BUILDING.md) for JDK, Rust, and Gradle build commands.

## Credits

- **wiyuka** — author of [Accelerated Recoiling](https://www.curseforge.com/minecraft/mc-mods/accelerated-recoiling)
- **VoiceLessQ** — author of [Ferrite](https://www.curseforge.com/minecraft/mc-mods/ferrite)
- **Sentron** (**Veexxd**) — author of **SectionFlow** (inspiration for the primitive full-cube `Entity#collide` fast-path)
- **Pulse-MC** — authors of [Pulse](https://github.com/Pulse-MC/Pulse) (GPL-3.0; `BlockCoalescer` adapted from `PulseBuffer.java`)

## License

Licensed under the **GNU General Public License v3.0 (GPL-3.0-only)** — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for third-party attributions.
