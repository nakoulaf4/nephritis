<p align="center">
  <img src="docs/logo.gif" alt="Nephritis" width="180" />
</p>

<h1 align="center">Nephritis</h1>
<p align="center">
  <em><strong>N</strong>ative <strong>E</strong>ntity <strong>P</strong>erformance &amp; <strong>H</strong>ybrid <strong>R</strong>ust <strong>I</strong>ndexing for <strong>T</strong>ick-<strong>I</strong>ntensive <strong>S</strong>ervers</em>
</p>

Nephritis is a general entity, explosion, and network performance mod for Minecraft **`1.20.1` through `26.1.2`** targeting **Forge**, **NeoForge**, and **Fabric** from a single Stonecutter codebase.

Every optimization preserves vanilla gameplay semantics (and ships with pure-Java fallbacks, bit-exact verification oracles, and automatic mod-compatibility yielding). The default network configuration (`codec=vanilla`) requires **no client mod** on servers.

> **Documentation:** [Technical Architecture & Optimizations](docs/ARCHITECTURE.md) · [Config, Presets & Commands](docs/CONFIG.md) · [Pathfinding Deep Dive](docs/PATHFINDING.md) · [Network Reference (EN)](docs/NETWORK.md) · [Настройка сети (RU)](docs/NETWORK_RU.md) · [Building](docs/BUILDING.md)

---

## Supported Versions

Every release publishes a single `-universal.jar` per Minecraft version that runs on both **Forge / NeoForge** and **Fabric** via native Jar-in-Jar:

| Minecraft | Supported Range | Forge / NeoForge | Fabric | Universal JAR |
|---|---|---|---|---|
| `1.20.1` | `1.20–1.20.1` | Forge `47.4+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.20.1-universal.jar` |
| `1.21.1` | `1.21–1.21.1` | NeoForge `21.1+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.21.1-universal.jar` |
| `1.21.4` | `1.21.4` | NeoForge `21.4+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.21.4-universal.jar` |
| `1.21.5` | `1.21.5` | NeoForge `21.5+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.21.5-universal.jar` |
| `1.21.8` | `1.21.8` | NeoForge `21.8+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.21.8-universal.jar` |
| `1.21.10` | `1.21.10` | NeoForge `21.10+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.21.10-universal.jar` |
| `1.21.11` | `1.21.11` | NeoForge `21.11+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc1.21.11-universal.jar` |
| `26.1.2` | `26.1–26.1.x` | NeoForge `26.1+` | Fabric Loader `0.16+` | `nephritis-2.1.0+mc26.1.2-universal.jar` |

Bundled Rust JNI binaries ship for **Windows x64**, **Linux x64**, **Linux ARM64**, and **macOS ARM64** across Java 17, 21, and 25 — no extra JVM arguments required, with automatic pure-Java fallback.

---

## Core Optimizations

Full implementation details, data structures, and safety invariants for every module are documented in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### Pathfinding & AI
- **Weighted JPS + Shared Cell Cache + Async `GoalField`:** Replaces vanilla A* for walking mobs while delegating block classification and malus pricing back to vanilla `WalkNodeEvaluator`. Crowds chasing a shared target (including caged/unreachable targets) share reverse shortest-path trees built off-thread on immutable cache snapshots with automatic synchronous fallback. Optional distance-based node-budget LOD is included in `Max Perf`.
- **Slowdown-Only Dynamic AI Activation (DAB, opt-in):** Throttles distant mob AI decisions (`GoalSelector` scanning & `Brain`) on a quadratic distance curve (`Max Perf` preset or `/nephritis dab on`) **without ever turning AI off** — preserving `noActionTime` despawn timers, active path following, smooth locomotion, water/lava swimming (`FloatGoal` every tick), and villager-lure mob farms.

### Entity Physics, Collisions & Queries
- **Zero-Copy Rust SIMD SoA Entity Engine (`EntitySoAStore`):** Per-`ServerLevel` 64-byte-aligned off-heap `DirectByteBuffer` SoA registry with dense swap-remove indexing, automatic zero-hardcode modded entity tiering (`Tier 0` Full SoA, `Tier 1` Partial SoA including single-part `ServerBossEvent` bosses, `Tier 2` Shadow Read-Only for multipart `PartEntity`/vehicles), and a single JNI batch per tick (`Pre-Tick Snapshot -> Rust SIMD Batch -> Lazy O(1) Apply`). Powers adaptive fine-cell 4-thread `cz`-strip SIMD cramming (Phase 1), lazy Morton `f32` SIMD spatial queries + O(1) `collectEntityCollisions` with multipart support (Phase 2), batch SIMD `NearestPlayer` for despawn/DAB (Phase 3), and instant-wake soft Adaptive Sleep for isolated idle Tier 0 mobs (Phase 4), guarded by an adaptive break-even gate (`>= 128`), a two-level Runtime Circuit Breaker, and live differential verification (`-Dnephritis.soa.verify=true`).
- **Rust SIMD / JNI Entity Cramming:** Batches `LivingEntity#pushEntities` once per tick per level using an O(1) tracked mob list and an AVX2/SSE2/NEON Rust kernel (with pure-Java fallback).
- **Spatial `AabbGrid` Index, Empty Typed-Query Skip & `ColliderSkip`:** Flat Structure-of-Arrays grid (Rust SIMD accelerated) that O(1)-skips empty `ServerLevel#getEntityCollisions` and empty typed `Level#getEntities` / `getEntitiesOfClass` scans without `@Redirect`.
- **Full-Cube `Entity#collide` & `findSupportingBlock` Fast-Paths:** Primitive `ThreadLocal` `int[]` collision solver with zero `AABB`/`VoxelShape` allocations over simple full-cube terrain, paired with O(1) interior `findSupportingBlock` lookups.
- **Line-of-Sight Fast DDA & `SensingCache`:** Zero-allocation 3-D DDA raycaster with chunk/section caching and a per-mob `Sensing` cache invalidated on movement or block edits.
- **Fluid Section Fast-Skip (`1.20.1`–`1.21.11`) & Item Merge Fast-Skip:** Skips empty-fluid chunk sections during fluid checks (auto-disabled on `26.1+`, where Mojang added `hasFluid()` natively) and skips `ItemEntity#mergeWithNeighbours` when no neighbor item exists within 0.5 blocks.

### Bit-Exact Explosions (`OptiTNT` Engine)
- **Fast Raycast & Exposure:** Accelerates `Explosion#explode` (`1.20.1`–`1.21.1`), `ServerExplosion#calculateExplodedPositions` (`1.21.4`–`26.1.2`), and `getSeenPercent` across all versions using a pooled L1-sized cost grid + bitset, exact IEEE-754 `THRESH` all-air step-count loop, step-0 early exit, per-explosion 3-D prefix-sum `ColliderMap`, zero-alloc DDA, per-tick `ExposureCache`, and `1.21.1` damage-to-knockback exposure reuse.
- **Bit-Identical Vanilla Parity:** Produces the exact same destroyed blocks, RNG state, knockback, and damage — live self-checkable via `-Dnephritis.explosion.verify=true` (`0/0/0` mismatches verified across `1.20.1`, `1.21.1`, `1.21.1 + Lithium`, and `26.1.2`).
- **Full Lithium Interoperability:** Automatically inspects Lithium's mixin config — runs all OptiTNT mixins directly alongside Lithium `0.15.4+` (`1.21.1`) and bridges Lithium's `performRayCast` via ASM on older Lithium ports (`1.20.1` Radium/Harium/Canary).

### Runtime Micro-Optimizations (`GaleMC` & World)
- **Always-Active Gale Optimizations:** O(1) per-registry `TagKey` bitset checks (`Holder.Reference#is`, `/reload`-safe), O(1) last-player despawn cache (`Mob#checkDespawn`, preserving Forge/NeoForge `MobDespawnEvent`), stationary planar `Entity#move` speed-factor skip, `TargetingConditions#test` squared-distance pre-check, empty `LivingEntity#tickEffects` skip, Enderman synchronous chunk-load guard, zero-stream `MobSensor` (`1.21+`) and `NearestVisibleLivingEntities`, distance-before-predicate `Level#getNearestPlayer`, and unrolled Voronoi + LUT `BiomeManager#getBiome`.
- **Lithium-Yielded World Helpers:** Zero-stream `GateBehavior`, empty-POI `SecondaryPoiSensor`, precomputed `CubePointRange`, idle furnace/sign ticker gating, and hopper first-non-empty extraction hints (all automatically yielded when any Lithium-family mod is installed).

### Networking & 3-Tier `BitsetSoA` Entity Tracking
- **Vanilla-Compatible Defaults (`codec=vanilla`):** **3-Tier `BitsetSoA` entity tracking** (`bitsetTracking=true`), packed VarInt/VarLong & bulk long-array chunk writes (`packedLongs=true`), server-thread `lazyExecute` wakeups (`deferWakeups=true`, `1.21+`), lazy tick-phase flush holds (`phaseFlush=true`), native Rust JNI `libdeflate` zlib, and server-side `ParticleStatus` filtering (`1.21.4+`).
- **Optional Direct-Link Codecs & Traffic Controls:** Negotiated `Zstd`/`LZ4` multi-packet frames (`nephritis:frames_v1`) with `SMALL` packet batching and optional exact `chunkCache=true` when both ends run Nephritis; plus opt-in chunk-level block-update coalescing (`BlockCoalescer`), particle backpressure shedding, crowded-mob velocity/push pacing, and adaptive Netty event-loop scaling.

---

## Benchmarks

All server benchmarks were run on dedicated servers pinned to P-cores (Intel Core i5-13400F, 4 GiB heap, Hard difficulty, zero extra JVM flags).

### 1. Entity Stress (`2000_husk`, Minecraft `1.21.1` NeoForge `21.1.268`, Java 21)

1,935 husks actively pathfinding and chasing 5 villagers:

| Setup | Avg MSPT (`Balanced`) | Avg MSPT (`Max Perf` + Slowdown DAB) |
|---|---:|---:|
| Vanilla | 254.6 ms | — |
| Lithium `0.15.4` | 226.6 ms | — |
| Moonrise `0.1.0-beta.15` | 216.2 ms | — |
| Async `0.2.0-alpha` | 60.8 ms | — |
| **Nephritis** *(solo)* | **18.1 ms** | **12.8 ms** |
| **Nephritis + Lithium `0.15.4`** | **14.8 ms** | **12.1 ms** |
| **Nephritis + Moonrise `0.1.0-beta.15`** | **14.7 ms** | — |
| **Nephritis + Async + Lithium** | **9.5 ms** | **5.0 ms** |

### 2. Explosions (`OptiTNT` Engine, Minecraft `1.21.1` NeoForge `21.1.268`, Java 21)

Warmed JIT (1 full warmup pass + 3 measured trials per scenario via `tick sprint`, median burst CPU time). Live oracle `-Dnephritis.explosion.verify=true` verified **0 / 0 / 0 mismatches** (`900` explosions, `175,167` `getSeenPercent` checks) alongside Lithium `0.15.4`:

| Scenario | Vanilla | Lithium `0.15.4` | **Nephritis** | **Nephritis + Lithium** | Speedup vs Vanilla |
|---|---:|---:|---:|---:|---:|
| 100 TNT on stone (mobs & items) | 209.1 ms | 134.1 ms | **74.2 ms** *(steady 60.0 ms)* | **60.3 ms** *(steady 59.6 ms)* | **3.5×** *(2.2× vs Lithium)* |
| 200 TNT stacked in water | 151.6 ms | 127.1 ms | **21.9 ms** *(steady 17.8 ms)* | **20.2 ms** *(steady 15.6 ms)* | **7.5×** *(6.3× vs Lithium)* |
| 100 TNT in mid-air | 106.8 ms | 92.4 ms | **21.6 ms** *(steady 20.0 ms)* | **22.5 ms** *(steady 19.4 ms)* | **4.7×–5.5×** *(4.1× vs Lithium)* |
| 500 TNT dense 5×10×10 blast | 1,070.6 ms | 789.6 ms | **199.0 ms** *(steady 193.8 ms)* | **174.8 ms** *(steady 167.0 ms)* | **6.1×** *(4.5× vs Lithium)* |

### 3. Network & `BitsetSoA` Entity Tracking

**Paired MSPT Audit (`1.21.1`, Williams-balanced fresh JVMs, 12 clients — [docs/NETWORK_TICKS.md](docs/NETWORK_TICKS.md)):**

| Loader / Runtime | MSPT Change (Median / Paired) | Blocks Lower | Server CPU | Heap Alloc | Netty Flushes |
|---|---:|---:|---:|---:|---:|
| Fabric `1.21.1` (Java 25, 24 blocks) | **−4.98%** / **−5.79%** | 22 / 24 | **−46.3%** | **−57.6%** | **−35.0%** |
| NeoForge `1.21.1` (Java 25, 12 blocks) | **−7.68%** / **−6.07%** | 11 / 12 | **−46.4%** | **−57.3%** | **−35.1%** |
| Fabric `1.21.1` (Java 21, 12 blocks) | **−8.58%** / **−8.69%** | 12 / 12 | **−32.9%** | **−56.6%** | **−35.0%** |

**Head-to-Head vs `PulseNet 1.1.0` (`26.1.2` Fabric, 8 Williams-balanced blocks, 32 fresh JVMs — [docs/NETWORK_PULSE.md](docs/NETWORK_PULSE.md)):**

| Profile | MSPT | p95 | CPU Cores | Alloc MB/s | Wire MB | Flushes |
|---|---:|---:|---:|---:|---:|---:|
| Vanilla (Fabric API) | 1.347 ms | 3.671 ms | 0.191 | 43.78 | 5.41 | 41,884 |
| `PulseNet 1.1.0` | 1.331 ms | 3.646 ms | 0.190 | 43.70 | 5.41 | 28,588 *(−31.7%)* |
| **Nephritis (`codec=vanilla`)** | **1.294 ms** | **3.572 ms** | **0.179** | **29.08** | 5.41 | **11,372** *(−72.8%)* |
| **Nephritis (`zstd` + `chunkCache`)** | **1.293 ms** | **3.551 ms** | **0.159** | **26.23** | **2.38** | **11,428** *(−55.9% wire)* |

**3-Tier `BitsetSoA` Entity Tracker (Java 25 single-thread; `0 / 1,783,040` oracle mismatches; live `1.21.1` & `26.1.2` 100% SHA-256 parity):**

| Scale (`VD=10`) | Vanilla $O(E \times P)$ | `BitsetSoA 3-Tier` | Speedup |
|---|---:|---:|---:|
| 32 players, 1,032 entities | 544.4 µs/tick | **113.4 µs/tick** | **4.8×** |
| 64 players, 2,064 entities | 1,082.5 µs/tick | **91.5 µs/tick** | **11.8×** |
| 128 players, 4,128 entities | 7,860.5 µs/tick | **656.4 µs/tick** | **12.0×** |
| 256 players, 4,256 entities | 118,392.3 µs/tick | **7,656.6 µs/tick** | **15.5×** |

---

## Compatibility

Nephritis automatically detects overlapping mods at mixin load time and yields only conflicting hooks while keeping orthogonal engines active (inspect live state via `/nephritis status`):

| Mod(s) | Automatic Behavior |
|---|---|
| **Lithium**, **Harium**, **Radium**, **Canary**, **RoadRunner**, **Plutonium**, **Barium**, **Cesium** | Yields overlapping hopper, sleeping block-entity, `GateBehavior`, `SecondaryPoiSensor`, and `CubePointRange` mixins. Inspects Lithium's mixin JSON to run full OptiTNT explosions directly when Lithium omits `world.explosions` (`1.21.1` Lithium `0.15.4+`), or bridges Lithium's `performRayCast` via ASM when `world.explosions` is active (`1.20.1`). Keeps Cramming, JPS Pathfinding, EntityQuery, ColliderSkip, CubeCollision, and always-active Gale optimizations running. |
| **Async**, **Skein** | Thread-safe JPS, pre-tick main-thread Rust cramming, off-thread `ExplosionSeenFast` guard, yields `tracking`/`bitsetTracking` (`Async` also yields `EntityQueryIndex`; `Skein` guards off-thread mutations). |
| **Moonrise** | Yields `LevelEntityQueryMixin`, `<1.21.4` `Explosion#explode()` mixins (keeping fast `getSeenPercent`), and `tracking`/`bitsetTracking`. |
| **Krypton**, **Krypton FNP**, **Krypton Hybrid**, **VeloNet**, **NotEnoughBandwidth**, **ViaFabric/ViaForge** | Surgically yields overlapping pipeline codecs / VarInt (plus `flush` for Krypton Hybrid/VeloNet); keeps `BitsetSoA`, `packedLongs`, `deferWakeups`, `phaseFlush`, `particleFilter`, and all entity engines active. |
| **VMP**, **PulseNet** | Surgically yields only overlapping tracking/flush/event-loop/particle hooks while keeping remaining network and entity engines active. |
| **ServerCore**, **ModernFix**, **FerriteCore**, **C2ME**, **ScalableLux**, **Noisium**, **Clumps**, **Packet Fixer**, **spark** | Full coexistence — zero hooks disabled. |
| **Sable**, **Valkyrien Skies**, **Create Aeronautics** | Yields fluid check skip, cube collision, explosion, and entity tracking mixins for sub-level physics compatibility. |
| **Generator Accelerator 2**, **Get It Together, Drops!**, **SectionFlow**, **OptiTNT**, **Accelerated Recoiling**, **Ad Astra** | Automatically yields or guards only the single overlapping subsystem (`FluidSection`, `ItemMerge`, `CubeCollision`, `Explosions`, `Cramming`, or multipart entity queries). |

Override Lithium detection in `config/nephritis-common.toml` (`lithiumCompat = "auto" | "force" | "off"`) or via `-Dnephritis.compat.lithium=auto|force|off`.

### Tested Modpacks

| Modpack | Loader / MC | Server Mods | Verified Status |
|---|---|---:|---|
| **All the Mods 10 (ATM10 `8.7`)** | NeoForge `1.21.1` | 468 | Clean boot & ticking, `0` Nephritis errors (`GITD` auto-yielded, `Ad Astra` multipart guarded). |
| **Create+ (`6.0.0-alpha-f`)** | NeoForge `1.21.1` | 106 | Clean boot & ticking alongside Create, Create Aeronautics, Sable, Lithium, C2ME, and Sinytra Connector. |
| **Vanilla Perfected (`1.0.0`)** | Fabric `1.21.1` | 86 | Clean boot & ticking alongside Lithium, C2ME, and VMP (surgical yield). |
| **Cobblemon Official (`1.8.4`)** | Fabric `1.21.1` | 35 | Clean boot & ticking alongside Cobblemon, Lithium, and Krypton (`BitsetSoA` + entity engines active). |
| **Better MC [BMC5 `v31`]** | NeoForge `1.21.1` | 225 | Clean boot with Lithium compat. |
| **Zombie Invade 100 Days (`2.3-Fix`)** | Forge `1.20.1` | 105 | Clean boot & ticking on Forge `1.20.1`. |

---

## Installation & Configuration

1. Drop the `-universal.jar` matching your Minecraft version into `mods/` (works on Forge, NeoForge, and Fabric).
2. Start the client or server once to generate `config/nephritis-common.toml` (entity/pathfinding/explosion/Gale settings) and `config/nephritis-network.properties` (network settings).
3. On Java 24+, you may optionally add `--enable-native-access=ALL-UNNAMED` to suppress the JVM's restricted-JNI notice (native JNI works either way, with automatic pure-Java fallback).
4. Configure live via:
   - **In-game GUI:** `Mods -> Nephritis -> Config` (Forge / NeoForge) or **Mod Menu** (Fabric)
   - **Commands (OP level 2+):** `/nephritis status`, `/nephritis soa`, `/nephritis preset apply <balanced|max_performance|vanilla_safe|compatibility>`, `/nephritis explosions ...`, `/nephritis gale ...`, `/nephritis dab ...`, `/nephritis network [status|reset]`
   - **Config files:** `config/nephritis-common.toml` (live reload) and `config/nephritis-network.properties` (restart-scoped)

Full configuration and command reference: [docs/CONFIG.md](docs/CONFIG.md) · [docs/NETWORK.md](docs/NETWORK.md).

---

## Credits

- **wiyuka** — author of [Accelerated Recoiling](https://www.curseforge.com/minecraft/mc-mods/accelerated-recoiling)
- **VoiceLessQ** — author of [Ferrite](https://www.curseforge.com/minecraft/mc-mods/ferrite) (MIT)
- **Sentron** (**Veexxd**) — author of **OptiTNT** (MIT; bit-exact explosion raycast, `getSeenPercent` DDA, `ColliderMap`, and `SeenCache` engine) and **SectionFlow** (inspiration for the primitive full-cube `Entity#collide` fast-path)
- **GaleMC / Leaf / Airplane authors** — [Gale](https://github.com/GaleMC/Gale) (GPL-3.0; adapted runtime micro-optimizations — see [LICENSES.md](LICENSES.md) for full GPL-3.0 §4 copyright notices)
- **Pulse-MC** — authors of [Pulse](https://github.com/Pulse-MC/Pulse) (GPL-3.0; `BlockCoalescer` adapted from `PulseBuffer.java`)

## License

Licensed under the **GNU General Public License v3.0 (GPL-3.0-only)** — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for all third-party licenses and copyright notices.
