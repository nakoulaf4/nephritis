# Configuration & Commands

Nephritis reads and writes `config/nephritis-common.toml` identically on Forge, NeoForge, and Fabric. Any explicit `-Dnephritis.*` JVM property takes priority on initial startup so server launch scripts are never overwritten.

## Network settings

The network module reads `config/nephritis-network.properties` when Mixins are
selected. Restart the affected process after a change. The live entity presets
and `/nephritis` commands leave existing connections alone. Each setting can
also be supplied as `-Dnephritis.network.<name>=<value>`.

Use `-Dnephritis.network.enabled=false` to disable every new network hook.
Set `packedLongs=false` to use Minecraft's long array writes, `bitsetTracking=false`
to restore vanilla `ChunkMap` entity visibility loops, `deferWakeups=false`
to wake Netty normally during buffered writes on 1.21+, `phaseFlush=false` to
disable tick-phase flush holds, or `particleFilter=false` to disable server-side
`ParticleStatus` filtering on 1.21.4+. Opt-in traffic controls
(`coalesceBlockUpdates`, `particleBackpressure`, `thinMobVelocity`, `pacePushedMobs`,
`networkThreadPerPlayer`/`networkThreads`) default to vanilla behavior.
The default protocol works with an unmodified peer. Only use `codec=zstd` or
`codec=lz4` on direct connections where both ends have the same codec and the
native JNI network library available. See [network settings and fallbacks](NETWORK.md).

## Presets

Presets can be picked from the in-game config screen (`Mods -> Nephritis -> Config` on Forge/NeoForge, or via Mod Menu on Fabric) or switched live via `/nephritis preset apply <name>`.

| Setting | `balanced` (default) | `max_performance` | `vanilla_safe` | `compatibility` |
|---|---|---|---|---|
| `pathfinding.enabled` | `true` | `true` | `true` | `true` |
| `pathfinding.weight` | `1.50` | `1.50` | `1.00` | `1.25` |
| `pathfinding.smooth` | `true` | `true` | `true` | `false` |
| `pathfinding.sharedCache` | `true` | `true` | `true` | `true` |
| `pathfinding.cacheTtlTicks` | `600` | `1200` | `400` | `300` |
| `pathfinding.goalFieldEnabled` | `true` | `true` | `true` | `false` |
| `pathfinding.goalFieldPartialEnabled` | `true` | `true` | `false` | `false` |
| `pathfinding.asyncGoalField` | `true` | `true` | `false` | `false` |
| `pathfinding.distanceLod` | `false` | `true` | `false` | `false` |
| `pathfinding.goalFieldSlots` | `16` | `24` | `8` | `4` |
| `pathfinding.goalFieldMaxNodes` | `2500` | `3500` | `1500` | `1500` |
| `entities.crammingEnabled` | `true` | `true` | `true` | `true` |
| `entities.crammingNative` | `true` | `true` | `true` | `true` |
| `entities.entityQueryCache` | `true` | `true` | `true` | `false` |
| `entities.entityQueryCandidates` | `false` | `true` | `false` | `false` |
| `entities.colliderSkip` | `true` | `true` | `true` | `false` |
| `entities.sensingCache` | `true` | `true` | `false` | `false` |
| `entities.fluidCheckSkip` | `true` | `true` | `true` | `false` |
| `entities.supportingBlockFastPath` | `true` | `true` | `true` | `false` |
| `entities.itemMergeFastPath` | `true` | `true` | `true` | `false` |
| `entities.cubeCollisionFastPath` | `true` | `true` | `true` | `false` |
| `entities.fastExplosions` | `true` | `true` | `true` | `false` |
| `entities.galeOptimizations` | `true` | `true` | `true` | `false` |
| `entities.dabEnabled` | `false` | `true` | `false` | `false` |
| `entities.dabStartDistance` | `24` | `24` | `24` | `24` |
| `entities.dabMaxTickFreq` | `20` | `20` | `20` | `20` |
| `compatibility.lithiumCompat` | `"auto"` | `"auto"` | `"auto"` | `"auto"` |

## Config Reference (`config/nephritis-common.toml`)

```toml
[general]
preset = "BALANCED"

[pathfinding]
enabled = true
weight = 1.50
smooth = true
sharedCache = true
cacheTtlTicks = 600
goalFieldEnabled = true
goalFieldPartialEnabled = true
asyncGoalField = true
distanceLod = false
goalFieldSlots = 16
goalFieldMaxNodes = 2500

[entities]
crammingEnabled = true
crammingNative = true
entityQueryCache = true
entityQueryCandidates = false
colliderSkip = true
sensingCache = true
fluidCheckSkip = true
supportingBlockFastPath = true
itemMergeFastPath = true
cubeCollisionFastPath = true
fastExplosions = true
galeOptimizations = true
dabEnabled = false
dabStartDistance = 24
dabMaxTickFreq = 20

[compatibility]
logMonitors = false
lithiumCompat = "auto"
```

Changing `compatibility.lithiumCompat` requires a restart because mixin filtering runs during bootstrap. Every other option applies immediately at runtime.

## Commands

All commands require OP level 2 (`LEVEL_GAMEMASTERS` on `1.21.11+`).

### General & Config

- `/nephritis status` — prints native backend, SIMD level, Lithium compat state, and live subsystem counters.
- `/nephritis preset list` — lists presets and marks the active one.
- `/nephritis preset apply <balanced|max_performance|vanilla_safe|compatibility>` — applies and saves a preset live.
- `/nephritis config show` — displays current runtime values.
- `/nephritis config save` — writes current runtime settings to `config/nephritis-common.toml`.
- `/nephritis config reload` — re-reads `config/nephritis-common.toml` from disk and applies it live.

### Pathfinding

- `/nephritis pathfinding on|off|status|reset` — toggle JPS engine, view stats, or reset after errors.
- `/nephritis pathfinding weight <1.0..3.0>` — set heuristic weight (`1.0` = strictly optimal, `1.5` = vanilla-like default).
- `/nephritis pathfinding smooth on|off` — straighten flat staircase segments.
- `/nephritis pathfinding cache on|off|clear|status` — manage the shared cell cache.
- `/nephritis pathfinding goalfield on|off|partial on|off|slots <1..32>|maxnodes <256..8192>|status` — tune shared reverse shortest-path trees.
- `/nephritis pathfinding async on|off|status` — toggle off-thread `GoalField` building (with automatic sync fallback).
- `/nephritis pathfinding lod on|off|status` — toggle distance-based pathfinding node-budget LOD for distant mobs.
- `/nephritis pathfinding verify on|off` — diagnostic oracle that checks every returned path against vanilla `getNeighbors`.
- `/nephritis pathfinding compare on|off` — diagnostic A/B runner comparing JPS against vanilla A*.

### Entities & Diagnostics

- `/nephritis cramming on|off|status` — toggle batched entity cramming.
- `/nephritis cramming backend native|java|status` — switch between Rust JNI and Java fallback.
- `/nephritis entityquery cache on|off|status|reset` — manage spatial `AabbGrid` candidate queries and oracle state.
- `/nephritis entityquery colliderskip on|off|status` — toggle empty entity collision short-circuiting.
- `/nephritis sensing on|off|status` — toggle `Sensing` line-of-sight cache and fast DDA raycaster.
- `/nephritis fluidskip on|off|status` — toggle per-section empty fluid check skipping (`1.20.1`–`1.21.11`; native on `26.1+`).
- `/nephritis supportfast on|off|status` — toggle O(1) full-cube `findSupportingBlock` fast-path.
- `/nephritis itemmerge on|off|status` — toggle zero-alloc isolated `ItemEntity` merge fast-skip.
- `/nephritis explosions on|off|status|verify on|off` — toggle bit-exact OptiTNT explosion optimization or live vanilla-comparison oracle.
- `/nephritis gale on|off|status` — toggle GaleMC runtime optimizations (`TagBitSetIndex`, despawn fast-path, `Entity#move` speed skip, `TargetingConditions` range check, empty `tickEffects` skip, Enderman chunk guard, zero-stream AI/biome/player helpers) and print live hit counters.
- `/nephritis dab on|off|status|startdist <12..64>|maxfreq <2..40>` — configure slowdown-only Dynamic AI Activation for distant mobs (never disables AI; keeps movement, swimming, and mob farms active).
- `/nephritis network [status|reset]` — display or reset live network module counters (deferred wakeups, phase holds/flushes, filtered/shed particles, coalesced block chunks, thinned/paced mob traffic, small-packet batches, active Netty loop mode).
- `/nephritis log monitors on|off|status` — periodic 100-tick MSPT and profiler bucket logs.
