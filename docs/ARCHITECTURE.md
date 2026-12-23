# Nephritis Technical Architecture & Optimizations Reference

This document describes the codebase structure, multi-version build pipeline, compatibility system, and internal mechanics of every optimization implemented in **Nephritis** (`1.20.1`–`26.1.2` across Forge, NeoForge, and Fabric).

For configuration keys, presets, and commands, see [docs/CONFIG.md](CONFIG.md). For deep network wire/protocol specifics and audit studies, see [docs/NETWORK.md](NETWORK.md), [docs/NETWORK_TICKS.md](NETWORK_TICKS.md), and [docs/NETWORK_PULSE.md](NETWORK_PULSE.md). For build instructions, see [docs/BUILDING.md](BUILDING.md).

---

## 1. Project Structure & Build System

### 1.1 Stonecutter Multi-Version Matrix

Nephritis maintains **one unified Java source tree** (`src/main/java`) preprocessed by **Stonecutter `0.10.1`** (`settings.gradle.kts`, `stonecutter.gradle.kts`) across **16 targets** covering **8 Minecraft branches**:

| Branch | Forge / NeoForge Target | Fabric Target | JDK | Universal Output JAR |
|---|---|---|---|---|
| `1.20.1` (`1.20–1.20.1`) | `1.20.1-forge` (`build.forge.gradle.kts`) | `1.20.1-fabric` (`build.fabric-remap.gradle.kts`) | Java 17 | `nephritis-<ver>+mc1.20.1-universal.jar` |
| `1.21.1` (`1.21–1.21.1`) | `1.21.1-neoforge` (`build.neoforge.gradle.kts`) | `1.21.1-fabric` (`build.fabric-remap.gradle.kts`) | Java 21 | `nephritis-<ver>+mc1.21.1-universal.jar` |
| `1.21.4` | `1.21.4-neoforge` | `1.21.4-fabric` (`build.fabric-remap.gradle.kts`) | Java 21 | `nephritis-<ver>+mc1.21.4-universal.jar` |
| `1.21.5` | `1.21.5-neoforge` | `1.21.5-fabric` (`build.fabric-remap.gradle.kts`) | Java 21 | `nephritis-<ver>+mc1.21.5-universal.jar` |
| `1.21.8` | `1.21.8-neoforge` | `1.21.8-fabric` (`build.fabric-remap.gradle.kts`) | Java 21 | `nephritis-<ver>+mc1.21.8-universal.jar` |
| `1.21.10` | `1.21.10-neoforge` | `1.21.10-fabric` (`build.fabric-remap.gradle.kts`) | Java 21 | `nephritis-<ver>+mc1.21.10-universal.jar` |
| `1.21.11` | `1.21.11-neoforge` | `1.21.11-fabric` (`build.fabric-remap.gradle.kts`) | Java 21 | `nephritis-<ver>+mc1.21.11-universal.jar` |
| `26.1.2` (`26.1–26.1.x`) | `26.1.2-neoforge` | `26.1.2-fabric` (`build.fabric.gradle.kts`, unobfuscated) | Java 25 | `nephritis-<ver>+mc26.1.2-universal.jar` |

Stonecutter branch directives (`//? if >=1.21.4 {`, `//? if forge {`, etc.) switch API differences cleanly in place (e.g., `Explosion` vs `ServerExplosion`, `MobSensor`, `VillagerData` `1.21.5+`, `npc.villager.Villager` `1.21.11+`, `LevelChunkSection#hasFluid` `26.1+`, `GuiGraphics` vs `GuiGraphicsExtractor` `26.1+`, and Fabric Intermediary vs Mojmap remapping).

### 1.2 Universal Jar-in-Jar Packaging

`./gradlew buildAllReleases` packages each Minecraft branch into a single `-universal.jar` (`build/releases/`):

```text
nephritis-<ver>+mc<mc>-universal.jar
├── META-INF/MANIFEST.MF                        (FMLModType: GAMELIBRARY)
├── META-INF/jarjar/metadata.json               (Forge/NeoForge Jar-in-Jar descriptor)
├── META-INF/jarjar/nephritis-...-<loader>.jar  (Forge or NeoForge JAR)
├── fabric.mod.json                             (Fabric JiJ wrapper, id: nephritis_universal)
├── META-INF/jars/nephritis-...-fabric.jar      (Fabric JAR)
└── logo.png
```

### 1.3 Repository Layout

```text
.
├── src/main/java/me/nakoulaf4/nephritis/
│   ├── Nephritis.java                  Entrypoint (Forge/NeoForge/Fabric), server lifecycle & tick hooks
│   ├── client/                         In-game config GUI (NephritisConfigScreen), Mod Menu hook, client net init
│   ├── command/                        /nephritis & /nephritis pathfinding Brigadier commands
│   ├── config/                         TOML persistence (NephritisConfig) & 4 presets (NephritisPreset)
│   ├── entity/                         Cramming, AabbGrid, ColliderSkip, CubeCollision, SupportingBlock,
│   │                                   FluidCheckSkip, FastLineOfSight, SensingCache, ItemMerge, Slowdown DAB
│   ├── explosion/                      OptiTNT-derived bit-exact explosion engine & Lithium bridge
│   ├── gale/                           GaleMC helpers (TagBitSetIndex, BiomeMathFast, GaleOptimizations)
│   ├── hopper/                         Hopper first-non-empty extraction hints (yielded to Lithium)
│   ├── mixin/                          Core mixins + NephritisMixinPlugin (compat & ASM bridge)
│   │   ├── explosion/                  Version-split explosion mixins (<1.21.4 & >=1.21.4)
│   │   ├── gale/                       GaleMC runtime micro-optimization mixins
│   │   └── network/                    Netty, ChunkMap BitsetSoA, codec, flush & traffic-control mixins
│   ├── monitor/                        MSPT buckets, profiler hooks, /nephritis status formatter
│   ├── nativebridge/                   JNI loader & pure-Java fallback dispatcher (NativeBridge, RustJniNative)
│   ├── network/                        3-Tier BitsetSoA tracker, wire codecs, flush gates, JNI bridge, traffic controls
│   ├── pathfinding/                    JpsPathEngine, JpsTerrain, PathSmoother, PathingEvents
│   │   └── jps/                        WJps, CellCache, ChangeLog, GoalField, AsyncGoalFieldWorker, SharedSearch
│   └── ticker/                         BlockEntityTickerGate (idle furnace/sign suspension, yielded to Lithium)
├── src/main/resources/
│   ├── nephritis.mixins.json           Mixin manifest with per-version ${extra_mixins}
│   └── assets/nephritis/natives/       Bundled JNI binaries (win-x64, linux-x64/arm64, macos-arm64)
├── rust/
│   ├── nephritis_native/               Rust SIMD JNI crate (cramming.rs, aabb.rs, simd.rs, jni.rs)
│   └── nephritis_net/                  Rust JNI network crate (libdeflate, Zstd, LZ4, AES-CFB8, batch/columns/chunks)
├── docs/                               Architecture, config, pathfinding, network, building & audit docs
└── versions/                           Per-target Stonecutter build properties & generated outputs
```

### 1.4 Native Rust JNI Architecture

Nephritis bundles two independent Rust JNI crates compiled for **Windows x64**, **Linux x64**, **Linux ARM64**, and **macOS ARM64** (zero required JVM flags; automatic pure-Java fallback if native loading is unavailable or disabled):

1. **`rust/nephritis_native` (`NativeBridge` + `RustJniNative`):**
   - `cramming.rs` + `simd.rs`: Runtime CPU feature detection (AVX2 / SSE2 / NEON / scalar) for batched entity-pushing pair evaluation and velocity accumulation.
   - `aabb.rs`: SIMD AABB overlap scanning over Structure-of-Arrays (SoA) bounds arrays for `AabbGrid`.
2. **`rust/nephritis_net` (`NetworkNative`):**
   - Native `libdeflater` zlib compression (for vanilla-compatible `codec=vanilla` connections), negotiated `Zstd` / `LZ4` multi-packet frames (`nephritis:frames_v1`), reversible entity movement columns (`columns.rs`), chunk packet deduplication/caching (`chunks.rs`), and contiguous RustCrypto `AES-128/CFB8` ciphering.

### 1.5 Surgical Compatibility Engine (`NephritisMixinPlugin`)

`NephritisMixinPlugin` implements `IMixinConfigPlugin` and inspects loaded mods and classpath mixin configs **before** mixins are applied, yielding only directly overlapping hooks while keeping orthogonal optimizations active:

- **Lithium family (`lithium`, `harium`, `radium`, `canary`, `roadrunner`, `plutonium`, `barium`, `cesium`):**
  - Always yields: `LevelChunkTickerGateMixin`, `FurnaceStackChangeMixin`, `SignEditorChangeMixin`, `HopperExtractHintMixin`, `ForgeHopperExtractHintMixin`, `LootableContainerExtractHintMixin`, `GateBehaviorMixin`, `ShufflingListAccessor`, `SecondaryPoiSensorMixin`, `CubePointRangeMixin`.
  - **Smart Explosion Inspection (`<1.21.4`):** Reads the detected Lithium port's mixin JSON (`lithium.mixins.json`, `radium.mixins.json`, `harium.mixins.json`, `canary.mixins.json`, etc.).
    - When `world.explosions` is **absent** (e.g., Lithium `0.15.4+mc1.21.1`), Nephritis applies **all** OptiTNT explosion mixins (`ExplosionRaycastMixin`, `ExplosionDamageCalcMixin`, `ExplosionSeenDedupeMixin`, `ExplosionSeenMixin`) directly alongside Lithium.
    - When `world.explosions.ExplosionMixin` or `block_raycast.ExplosionMixin` **is** active (e.g., `1.20.1` Radium/Harium/Canary/Lithium `0.11.x`), Nephritis yields `ExplosionRaycastMixin` and activates `ExplosionLithiumBridgeMixin` (priority `1500`) to route Lithium's `performRayCast` straight into `ExplosionRayEngine.computePacked(...)` via ASM.
  - On `1.21.4+`: `ServerExplosionMixin` (priority `900`) runs cleanly alongside Lithium.
- **Multithreaded entity mods (`async`, `skein`):** Switches `CrammingDispatcher` to single pre-tick main-thread execution, enables thread-safe JPS / off-thread `ExplosionSeenFast` guard, yields `tracking`/`bitsetTracking`, and yields `EntityQueryIndex` eagerly for `Async` (or guards off-thread mutations with fallback for `Skein`).
- **Moonrise (`moonrise`):** Yields `LevelEntityQueryMixin`, `<1.21.4` `Explosion#explode()` mixins (keeping fast `getSeenPercent` active), and `tracking`/`bitsetTracking`.
- **Sub-level physics (`sable`, `valkyrienskies`, `aeronautics`):** Yields `EntityFluidSkipMixin`, `LevelChunkSectionFluidMixin`, `EntityCubeCollisionMixin`, explosion mixins, and `tracking`/`bitsetTracking`.
- **Single-feature overlaps:** Auto-yields `ItemEntityMergeMixin` (`getittogetherdrops`), `LevelChunkSectionFluidMixin` (`generatoraccelerator2`, falling back to `maybeHas`), `EntityCubeCollisionMixin` (`sectionflow`), explosion mixins (`optitnt`), cramming (`acceleratedrecoiling`), and surgical network overlaps (`krypton*`, `velonet`, `nebw`, `via*`, `vmp`, `pulsenet`).

---

## 2. Pathfinding Engine (`pathfinding/`)

**Mixins:** `PathFinderMixin`, `LevelPathLogMixin`, `LevelChunkPathChangeMixin`  
**Config:** `[pathfinding]` (`enabled`, `weight`, `smooth`, `sharedCache`, `cacheTtlTicks`, `goalFieldEnabled`, `goalFieldPartialEnabled`, `asyncGoalField`, `distanceLod`, `goalFieldSlots`, `goalFieldMaxNodes`)

### 2.1 Scope & Vanilla Delegation

`PathFinderMixin` intercepts `PathFinder#findPath` for standard walking mobs (`WalkNodeEvaluator`, single target, step height `< 2.0`). Any flying, swimming, amphibious, modded `NodeEvaluator` subclass, or multi-target query is passed straight to vanilla A*. Block passability and malus pricing always delegate through vanilla `WalkNodeEvaluator` (`getBlockPathType` on `1.20.1`, `getPathTypeOfMob`/`getPathType` with `PathfindingContext` on `1.21.1+`) so modded blocks and custom mob rules remain intact.

### 2.2 Shared `CellCache` & Incremental `ChangeLog`

Mobs sharing an identical movement fingerprint (malus table, door/float/fence flags, bounding box width/height, step height, rail context) share a single `CellCache` storing packed 4×4×4 voxel blocks (2 bytes per cell: `PathType` + flags).  
`LevelChunkPathChangeMixin` and chunk load/unload listeners record block edits into a per-level `ChangeLog`. Before serving a search, `CellCache` replays only changed coordinates and increments its invalidation `epoch`, avoiding full-cache flushes while remaining TTL-bounded (`cacheTtlTicks`, default `600`).

### 2.3 Weighted Jump-Point Search (`WJps`) & `PathSmoother`

- Runs Weighted JPS (`weight = 1.50` in `Balanced`, `1.00` strictly optimal in `Vanilla Safe`) over `CellCache`, skipping symmetrical open-grid expansions.
- `PathSmoother` straightens flat-floor staircase segments without crossing higher-malus cells.
- Exact `(start, target, reach)` queries within the same tick/epoch hit a per-key memoization table in O(1).

### 2.4 Crowd `GoalField` (Full & Partial) + Off-Thread Async Worker

- When multiple mobs of the same fingerprint target the same block, `SharedSearch` constructs a reverse-Dijkstra shortest-path tree (`GoalField`, up to `goalFieldMaxNodes`, default `2500`) rooted at the target.
- Every subsequent mob in the crowd reads its complete path by walking parent pointers in $O(\text{path length})$ time instead of running a graph search.
- **Partial `GoalField`:** When a target is enclosed or unreachable (e.g., a caged villager in a farm), the first search locates the best reachable boundary cell and seeds a partial `GoalField` from it so the rest of the crowd reuses that tree too.
- **LRU Ring (`goalFieldSlots`, default `16`):** Keeps up to 16 active `GoalField`s per movement fingerprint so moving/pacing targets do not thrash cached trees.
- **Async Off-Thread Building (`AsyncGoalFieldWorker`):** Takes a copy-on-read immutable snapshot of `CellCache` (`CellCache.snapshot()`). Bounded daemon worker threads (1–2 threads) **never** touch Minecraft `Level`, `LevelChunk`, `BlockState`, or `Mob` objects. Completed fields return via a lock-free `ConcurrentLinkedQueue` and are installed only if the cache `epoch` still matches. Any snapshot miss (`SnapshotMiss`), full queue, or error falls back immediately to synchronous execution.

### 2.5 Distance LOD & Safety Nets

- **Distance LOD (`distanceLod`, `Max Perf` preset):** Scales down pathfinding expansion node budgets for mobs far from any player (`>32` / `>64` blocks).
- **Circuit Breaker:** Three unexpected exceptions auto-disable JPS and hand back to vanilla until `/nephritis pathfinding reset`.
- **Diagnostic Oracle (`/nephritis pathfinding verify on`):** Validates every returned path step-by-step against vanilla `WalkNodeEvaluator#getNeighbors`.

---

## 3. Entity Physics, Spatial Indexing & Perception (`entity/`)

### 3.1 Batched Rust SIMD Entity Cramming (`CrammingDispatcher`, `LivingEntityMixin`)

- **Vanilla bottleneck:** Every living entity independently calls `LivingEntity#pushEntities` every tick, querying nearby pushable entities one-by-one ($O(N \cdot k)$ Java calls and `AABB` allocations).
- **Optimization:** `LivingEntityMixin` suppresses per-entity `pushEntities` and registers pushable living entities in an O(1) tracked list per `ServerLevel`. Once per server tick (`CrammingDispatcher`), Nephritis packs entity coordinates, bounding radii, team/vehicle/pushable flags into flat reusable primitive arrays and dispatches the entire level in one JNI call to `rust/nephritis_native/src/cramming.rs` (AVX2/SSE2/NEON spatial grid + vectorized repulsion + cramming damage counting).
- **Fallback & Threading:** Automatically falls back to an equivalent pure-Java batched solver if JNI is unavailable or toggled off (`/nephritis cramming backend java`). When `Async` or `Skein` is detected, cramming runs once pre-tick on the main server thread before parallel entity ticking begins.

### 3.2 Spatial `AabbGrid`, `EntityQueryIndex` & `ColliderSkip`

- **Mixins:** `LevelEntityQueryMixin`, `EntitySpatialIndexMovementMixin`, `EntityCollideSkipMixin`
- **Mechanism:** Maintains a per-level flat SoA spatial hash grid (`AabbGrid`) updated incrementally on entity add/remove/position change (`EntitySpatialIndexMovementMixin`).
  - **Empty Typed-Query Fast-Skip (`entityQueryCache`):** Even when full candidate replacement is off, typed `Level#getEntities` / `getEntitiesOfClass` queries (e.g., `NearestAttackableTargetGoal`, hopper pickups, XP orbs) check the grid's bitmask/occupancy in O(1) and return an empty list immediately when no matching entity exists in the overlapping cells.
  - **Candidate Replacement (`entityQueryCandidates`, `Max Perf`):** Evaluates overlapping entity bounding boxes via Rust SIMD (`aabb.rs`) or Java SoA arrays, guarded by an automatic vanilla comparison oracle and `Ad Astra` multipart fallback.
  - **`ColliderSkip` (`EntityCollideSkipMixin`):** Short-circuits empty `ServerLevel#getEntityCollisions` calls without `@Redirect` whenever `AabbGrid` proves no collidable entity overlaps the movement box.

### 3.3 Primitive Full-Cube `Entity#collide` Fast-Path (`CubeCollisionFastPath`, `EntityCubeCollisionMixin`)

- **Vanilla bottleneck:** `Entity#collide` allocates a `VoxelShape` list (`getBlockCollisions`), sweeps `Shapes.collide` axis-by-axis (`Y`, then `X`/`Z`), and performs a full `getEntityCollisions` scan over the unclipped movement volume even for mobs walking across flat full-cube terrain.
- **Optimization:** Intercepts `Entity#collide` for standard mobs whose sweep touches only simple full-cube blocks (`Block`, grass/podzol/mycelium, sand, gravel, ice, magma, `RotatedPillarBlock`, `DropExperienceBlock`) using a `ThreadLocal` primitive `int[]` buffer with zero `AABB`/`VoxelShape` allocations:
  1. **Single-Section Fast-Path:** Reads `LevelChunkSection` directly without `BlockPos` allocations when the sweep stays inside one chunk section.
  2. **Overhang Fringe Verification:** Verifies edge fringe blocks to preserve exact clipping on block corners.
  3. **Deferred Entity Collisions:** Queries `getEntityCollisions` only over the **already-clipped** movement envelope (and skips via `ColliderSkip` when empty).
  4. **Strict Fallbacks:** Hands back to vanilla whenever step-up (`maxUpStep`), non-full-cube blocks, custom collision shapes, world borders, or modded sub-level physics (`Sable`, `Valkyrien Skies`, `Create Aeronautics`, `SectionFlow`) are involved.

### 3.4 Supporting-Block Fast-Path (`SupportingBlockFastPath`)

- Intercepts `CollisionGetter#findSupportingBlock` and checks the single block directly beneath the entity's interior footprint directly in the `LevelChunkSection`. When it is a simple full solid cube, returns immediately in O(1) without a `VoxelShape` sweep; falls back to vanilla on block edges, slabs, stairs, fences, and partial blocks.

### 3.5 Per-Section Fluid Check Fast-Skip (`FluidCheckSkip`, `LevelChunkSectionFluidMixin`, `EntityFluidSkipMixin`)

- **Target:** `1.20.1`–`1.21.11` (automatically disabled on `26.1+` where Mojang introduced `LevelChunkSection#hasFluid()` natively).
- **Mechanism:** Maintains a lazily computed per-section fluid block count updated on `LevelChunkSection#setBlockState`. `EntityFluidSkipMixin` short-circuits `Entity#updateFluidHeightAndDoFluidPushing` whenever every overlapping chunk section has `fluidCount == 0`. When `Generator Accelerator 2` is present, yields `LevelChunkSectionFluidMixin` and falls back to `LevelChunkSection#maybeHas`.

### 3.6 Fast Line-of-Sight DDA & `SensingCache` (`FastLineOfSight`, `SensingCache`, `SensingCacheMixin`)

- **Fast DDA (`FastLineOfSight`):** Replaces vanilla `ClipContext` allocation + `BlockGetter#clip` in `LivingEntity#hasLineOfSight` with an exact zero-allocation 3-D Amanatides–Woo DDA raycaster featuring chunk/section caching, instant `AIR` skipping, and zero `getFluidState` calls for `Fluid.NONE`.
- **Per-Mob `SensingCache`:** Caches line-of-sight results across repeated AI target checks within the same mob/target position bucket and invalidates automatically on movement or intervening block changes.

### 3.7 Zero-Alloc Item Merge Fast-Skip (`ItemMergeFastPath`, `ItemEntityMergeMixin`)

- Short-circuits `ItemEntity#mergeWithNeighbours` with zero `AABB` or `List` allocations whenever `AabbGrid` proves no other `ItemEntity` exists within 0.5 blocks. Automatically yielded when `Get It Together, Drops!` is installed.

---

## 4. Slowdown-Only Dynamic AI Activation (`DynamicAiThrottle`, `MobAiThrottleMixin`)

**Config:** `entities.dabEnabled` (`false` in `Balanced`, `true` in `Max Perf`), `dabStartDistance` (`24`), `dabMaxTickFreq` (`20`)

Unlike traditional DAB implementations that cancel `Mob#serverAiStep()` completely on skipped ticks (freezing mobs in water, breaking villager-lure farms, and desyncing path following), Nephritis uses a **4-tier slowdown-only state machine**:

1. **Quadratic Distance Schedule:** Computes `freq = clamp(round(dist² / startDist²), 1, maxTickFreq)` from the nearest player (`freq <= 4` while in water/lava, `freq <= maxTickFreq / 2` while actively pursuing a target).
2. **Every tick, `noActionTime` still increments** so vanilla despawn timers never drift.
3. **Tick classification (`classify`):**
   - `TICK_FULL` (every `freq`-th tick, or near players / boss / raid / player-ridden / leashed mobs): Runs full vanilla `serverAiStep()`.
   - `TICK_SLOW_GOALS` (every tick in water/lava, or every `max(2, freq / 2)` ticks on land): Ticks running goals (`goalSelector.tickRunningGoals(false)` — keeping `FloatGoal` swimming active!), plus `navigation.tick()`, `moveControl.tick()`, `lookControl.tick()`, and `jumpControl.tick()`.
   - `TICK_SLOW_MOVE` (whenever `!navigation.isDone() || moveControl.hasWanted()`): Keeps smooth path following and locomotion ticking without running expensive target/goal selector scans.
   - `TICK_SLOW_IDLE` (stationary distant mob with no active path): Skips full goal/sensor scanning until its next scheduled `TICK_SLOW_GOALS` or `TICK_FULL` tick.

Result: Mob farms, water streams, and villager lure traps continue working naturally while cutting distant AI CPU by 80–90%.

---

## 5. Bit-Exact Explosion Engine (`explosion/` — adapted from OptiTNT)

**Mixins:** `BlockBehaviourAccessor`, `EntityBasedCalcAccessor`, `LegacyRandomAccessor`, `ExplosionChunkEpochMixin`, `ExplosionBlockEntityEpochMixin`, `PrimedTntAccessor` (`>=1.21`), `ExplosionAccessor` (`<1.21.4`), `ExplosionRaycastMixin` (`<1.21.4`), `ExplosionSeenMixin` (`<1.21.4`), `ExplosionDamageCalcMixin` (`1.21.1`), `ExplosionSeenDedupeMixin` (`1.21.1`), `ExplosionLithiumBridgeMixin` (`<1.21.4`), `ServerExplosionMixin` (`>=1.21.4`, priority `900`)  
**Config:** `entities.fastExplosions` (`true` by default; `/nephritis explosions on|off|status|verify on|off`, `-Dnephritis.explosion.verify=true`)

Every optimization in this module is **bit-exact**: identical destroyed `BlockPos` set, identical RNG consumption, identical entity exposure/knockback/damage, self-verifiable live against vanilla via `-Dnephritis.explosion.verify=true` (verified **0/0/0 mismatches** across `1.20.1`, `1.21.1`, `1.21.1 + Lithium`, and `26.1.2`).

### 5.1 Block Raycast Engine (`ExplosionRayEngine`)

- **Precomputed 1,352-Ray Direction Table:** Eliminates per-ray `Math.sqrt` and division across the `16×16×16` cube shell.
- **Pooled L1-Sized `Grid` (`16³` for `radius <= 4`, `32³` for `radius <= 8`):** A `ThreadLocal` pooled flat `float[] cost` array + `long[] bits` deduplication bitset + sparse `touched[]` reset list caches each voxel's blast resistance across all 1,352 rays, avoiding repeated chunk lookups and `HashSet<BlockPos>` boxing. (Larger radii seamlessly spill into a `Long2FloatOpenHashMap` + `LongOpenHashSet`.)
- **All-Air Shortcut & `THRESH` Exact Step-Count Loop:** When every overlapping chunk section is `hasOnlyAir()` and `ExplosionCalcInfo` confirms no custom `shouldBlockExplode`, runs `runAllAirCounted` using a binary-searched exact float threshold table (`THRESH[0..96]`) matching IEEE-754 repeated subtraction (`p -= 0.22500001F`) bit-for-bit, with positive-coordinate `(int)` truncation instead of `Mth.floor`.
- **Step-0 Center Early Exit:** After ray 0 resolves the center block's cost `c0` (e.g., TNT submerged in water or encased in obsidian), any subsequent ray with `power - c0 <= 0` exits immediately while still consuming its exact `rnd.nextFloat()`.
- **`ExplosionCalcInfo`:** Classifies `ExplosionDamageCalculator` (`BASE`, `EntityBasedExplosionDamageCalculator`, `PORTAL`, `SIMPLE`, `OTHER`) using cached `ClassValue` override checks so modded calculators with custom block resistance or `shouldBlockExplode` hooks remain 100% faithful.

### 5.2 Fast Entity Exposure (`ExplosionSeenFast`, `ExplosionColliderMap`, `ExplosionSeenCache`)

- **`ExplosionColliderMap`:** Builds a tiny per-explosion 3-D prefix-sum table of non-empty collision shapes around the blast center (verifying loader-correct `getCollisionShape` override via `MappingResolver` on Fabric `<26.1`, SRG `m_5939_` on Forge `1.20.1`, and Mojmap `getCollisionShape` on NeoForge / `26.1+`). Any entity AABB whose 3-D prefix-sum query returns `0` immediately returns `1.0F` exposure in O(1) without casting a single sample ray.
- **Zero-Alloc `fullCubeHit` DDA:** For partially occluded entities, traces each sample ray through cached chunk sections using primitive DDA and direct full-cube collision checks, falling back to vanilla `ClipContext` on non-full-cube blocks.
- **Per-Tick `ExposureCache` & `blockEpoch`:** `ExplosionChunkEpochMixin` and `ExplosionBlockEntityEpochMixin` bump an `AtomicInteger` `blockEpoch` on block/entity-block changes. Multiple explosions detonating at the same tick/position against identical entity boxes reuse exact `getSeenPercent` results when `blockEpoch` is unchanged.
- **`1.21.1` Damage-to-Knockback Dedupe (`ExplosionDamageCalcMixin` + `ExplosionSeenDedupeMixin`):** Vanilla `1.21.1` calls `getSeenPercent` twice per entity (once in `getEntityDamageAmount`, once in `Explosion#explode` for knockback). Nephritis stashes the first result and reuses it for knockback whenever `entity.hurt()` did not mutate position, bounding box, or `blockEpoch`.
- **Thread-Safety Guard:** `ExplosionSeenFast` verifies `ExplosionOptimizer.isServerThread(level)` before using thread-local caches so `Async`/`Skein` off-thread calls stay race-free.

### 5.3 Lithium Interoperability (`ExplosionLithiumBridge`)

- On Lithium `0.15.4+mc1.21.1` (where `world.explosions` is omitted from `lithium.mixins.json`), Nephritis detects this automatically and applies all OptiTNT mixins directly, combining OptiTNT's ray engine with Lithium's zero-alloc `EntityBasedExplosionDamageCalculator` and `inline_block_access`.
- On Lithium ports that **do** enable `world.explosions.ExplosionMixin` / `block_raycast.ExplosionMixin` (`1.20.1` Radium/Harium/Canary/Lithium `0.11.x`), `ExplosionLithiumBridgeMixin` patches Lithium's `@Unique performRayCast` in `postApply` via ASM to invoke `ExplosionRayEngine.computePacked(...)` once per `LongOpenHashSet` (with a `ThreadLocal<BridgeState>` re-entrancy guard and clean fallback to the cloned `nephritis$lithiumOrigPerformRayCast` method whenever fast explosions are disabled or non-applicable).

---

## 6. GaleMC Runtime Micro-Optimizations (`gale/`, `mixin/gale/`)

**Config:** `entities.galeOptimizations` (`true` in `Balanced`, `Max Perf`, `Vanilla Safe`; `false` in `Compatibility`; `/nephritis gale on|off|status`)

All 13 GaleMC-adapted mixins target pure hot-path overhead with zero gameplay changes and full modded safety:

### 6.1 Always Active (Solo & Alongside Lithium)

| Mixin / Helper | Vanilla Target | Mechanism & Safety Invariant |
|---|---|---|
| `TagKeyMixin` + `HolderReferenceTagMixin` + `TagBitSetIndex` | `Holder.Reference#is(TagKey)` | Assigns a dense per-registry bit index to each `TagKey` (`AtomicInteger` counter) and caches a compact `long[]` bitset on each `Holder.Reference` inside `bindTags()`. Replaces `Set.contains(TagKey)` hashing with a 2-instruction bit test `(bits[idx >>> 6] & (1L << idx)) != 0`. Clears bitset on `bindTags` (`/reload`-safe) and falls back to `tags.contains(key)` for non-interned/out-of-range keys. |
| `MobDespawnMixin` | `Mob#checkDespawn()` | `@Redirect` on `Level#getNearestPlayer` caches the last closest valid player (`WeakReference<Player>`) on each `Mob`; re-checks distance in O(1) before scanning all players. Because it redirects only the player lookup inside `checkDespawn`, Forge/NeoForge `MobDespawnEvent` and vanilla despawn distances remain 100% intact. |
| `EntitySpeedFactorMixin` | `Entity#move()` | Skips `Entity#getBlockSpeedFactor()` (block-state lookup beneath entity) when planar displacement `|dx| <= 1e-6 && |dz| <= 1e-6`, avoiding redundant chunk lookups for stationary/vertical-only entities. |
| `TargetingConditionsMixin` | `TargetingConditions#test(...)` | Injects at `HEAD` (`2-arg` on `<1.21.4`, `3-arg` on `>=1.21.4`) to reject out-of-range targets via `distSq > max(range, 2.0)²` before evaluating invisibility, visibility multipliers, or custom predicates. |
| `LivingEntityEffectsMixin` | `LivingEntity#tickEffects()` | Returns immediately at `HEAD` when `activeEffects.isEmpty() && !effectsDirty`, skipping iterator setup and `updateInvisibilityStatus` for mobs with zero potion effects. |
| `EnderManTeleportMixin` | `EnderMan#teleport(double, double, double)` | Checks `level.getChunkNow(x >> 4, z >> 4) == null` before calling `getBlockState`, preventing Endermen from triggering synchronous chunk loads on unloaded border chunks. |
| `MobSensorMixin` (`>=1.21`) | `MobSensor#checkForMobsNearby` | Replaces Java Stream allocation + `Optional` pipeline with a direct indexed loop over nearby living entities. |
| `NearestVisibleMixin` | `NearestVisibleLivingEntities#findClosest` | Adds empty-list fast exit and replaces stream iteration with an indexed `for` loop. |
| `EntityGetterNearestPlayerMixin` | `Level#getNearestPlayer(...)` (`EntityGetter`) | Targets `Level` implementing `EntityGetter` (compatible with Forge `1.20.1` Mixin 0.8.5); uses an indexed `players()` loop, precomputes `maxDistSq`, and checks squared distance **before** evaluating the predicate. |
| `BiomeManagerMixin` + `BiomeMathFast` | `BiomeManager#getBiome` | Replaces the 8-iteration Voronoi loop and per-corner hash math with an unrolled 8-corner distance comparison and a precomputed 1,024-entry `FIDDLE_TABLE`. |

### 6.2 Active Solo (Automatically Yielded When Lithium Is Detected)

| Mixin | Vanilla Target | Mechanism |
|---|---|---|
| `GateBehaviorMixin` + `ShufflingListAccessor` | `GateBehavior#tickOrStop` | Single-pass indexed loop over `ShufflingList` entries, eliminating Java Stream allocations in villager/piglin/warden brain ticks. |
| `SecondaryPoiSensorMixin` | `SecondaryPoiSensor#doTick` | Early-exits when the villager's profession has an empty `secondaryPoi` set (using version-aware `VillagerData` `<1.21.5`/`>=1.21.5` and `npc.villager.Villager` `>=1.21.11`) and reuses a `BlockPos.MutableBlockPos` during the scan. |
| `CubePointRangeMixin` | `CubePointRange#getDouble` / `size` | Precomputes `size = parts + 1` and `scale = 1.0 / parts` at construction, replacing per-call integer addition and floating-point division with multiplication. |

---

## 7. Idle Block Entity Gate & Hopper Hints (`ticker/`, `hopper/`)

Both subsystems are **automatically yielded** whenever a Lithium-family mod is detected (since Lithium provides equivalent sleeping block-entity and hopper inventory-listener optimizations):

- **`BlockEntityTickerGate` (`LevelChunkTickerGateMixin`, `FurnaceStackChangeMixin`, `SignEditorChangeMixin`):** Suspends server ticker invocation for idle furnaces (not lit, no fuel/smeltable input) and idle signs until an inventory or editor mutation wakes them.
- **`HopperExtractHint` (`HopperExtractHintMixin`, `ForgeHopperExtractHintMixin`, `LootableContainerExtractHintMixin`):** Tracks the index of the first non-empty slot in `RandomizableContainerBlockEntity` so hoppers pulling from mostly-empty containers avoid scanning leading empty slots every cooldown.

---

## 8. Network Module & 3-Tier `BitsetSoA` Entity Tracker (`network/`, `rust/nephritis_net`)

Configured independently via `config/nephritis-network.properties` (overridable via `-Dnephritis.network.<key>=<value>`). Default settings (`codec=vanilla`) are **100% vanilla-client compatible**.

### 8.1 3-Tier `BitsetSoA` Entity Tracker (`BitsetTrackerCore`, `BitsetEntityTracker`, `ChunkMapMixin`, `PlayerChunkSenderMixin`)

- Replaces vanilla's $O(E \times P)$ `ChunkMap` entity-to-player visibility scans (`move`, `tick`, `addEntity`, `removeEntity`) with a pure-Java 3-tier spatial index (`r=5`, `r=9`, `r=viewDistance+1` chunk bands).
- Tracks player visibility using dynamically sized `long[]` bitsets scaling past 512 players with `free_list` slot reuse, `AND-NOT` bulk despawn masks, `TZCNT` (`Long.numberOfTrailingZeros`) dirty-filtered candidate loops, a dedicated `spectatorMask`, and `PlayerChunkSender` chunk-sent/drop hooks (`1.21+`).
- Verified against vanilla with `0 / 1,783,040` oracle mismatches and 100% live SHA-256 packet parity.

### 8.2 Wire Framing, Wakeups, Flush Windows & Codecs

- **Wire Serialization (`WireIntegers`, `WireLongs`, `IntegerMixin`, `LongMixin`, `LongArrayMixin`):** Packed VarInt/VarLong writes and bulk `ByteBuf` long-array chunk encoding (`packedLongs=true`).
- **Netty Wakeups & Tick-Phase Flushes (`BufferedWrites`, `PhaseFlush`, `FlushGate`, `TickWindow`):**
  - `deferWakeups=true` (`1.21+`): Batches server-thread Netty writes via `lazyExecute`, avoiding per-packet selector wakeups.
  - `phaseFlush=true`: Holds flushes across `beforeTick`, `afterTick`, `pollTask`, and (`1.21.10+`) `PacketProcessor.processQueuedPackets()`, flushing once per phase boundary.
- **Native JNI Compression & Encryption (`NetworkNative`, `ZlibEncoder`, `CipherStream`):** Uses Rust `libdeflater` for vanilla zlib packets and contiguous-buffer RustCrypto `AES-128/CFB8` encryption across Java 17/21/25.
- **Optional Negotiated Frames (`codec=zstd` / `codec=lz4`, `NetworkHello`, `BatchEncoder`, `BatchDecoder`):** Direct Nephritis-to-Nephritis connections negotiate `nephritis:frames_v1` for ordered multi-packet Zstd/LZ4 frames, `SMALL` gameplay-packet batching, reversible short entity movement columns, and optional exact `chunkCache=true`.
- **Server-Side Particle & Traffic Controls:**
  - `particleFilter=true` (`1.21.4+`): Honors each client's `ParticleStatus` on the server before encoding packets.
  - Opt-in (`false` by default): `coalesceBlockUpdates` (`BlockCoalescer`, adapted from Pulse GPL-3.0 with non-block ordering barriers and fake-block/state-mismatch skip), `particleBackpressure`, `thinMobVelocity`, `pacePushedMobs` (`MobTrafficControl`), and `networkThreadPerPlayer` (`NetworkEventLoops` with `LeastLoadedChooser`).
