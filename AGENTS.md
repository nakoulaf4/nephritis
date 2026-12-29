# Nephritis Engineering & Performance QA Rules

These rules apply to every optimization, bugfix, and release task in this repository.

## 1. Mandatory Audit Protocol (No Blind Spots)

1. **Static anti-pattern gate before building:**
   Run `python bench/spark_audit.py --check-code` after any mixin or hot-path edit. Fix every `[FAIL]` before compiling.
2. **Unfiltered Spark inspection after benchmarking:**
   Never rely only on total MSPT or hardcoded subsystem allowlists. Always run:
   ```
   python bench/spark_audit.py <base.sparkprofile> <new.sparkprofile>
   ```
   Inspect **every** method under `tickServer` with `>= 1.0%` self-time and every `[FLAG]` / `[NEW!]` anti-pattern.
3. **High-scale + multi-target coverage:**
   Include at least one high-entity multi-target scenario (`>= 3,000` mobs and `>= 20` active targets) alongside `2000_husk`, rough 3D terrain, and non-cube collisions. Small 5-target / 2,000-mob benches hide slot thrashing and sub-1% overhead that scales into multi-millisecond regressions at 6,000+ entities.
4. **Headless player-count blind spot:**
   Headless benchmark servers have `0` connected players, so `ChunkMap$TrackedEntity.broadcast`, `ServerEntity.sendChanges`, and viewer-list iteration do **not** appear in headless Spark profiles (`BLIND_SPOT_NO_PLAYERS`). Whenever modifying `TrackingMixin`, `BitsetTrackerCore`, or any player/viewer path, audit allocations, iterator usage, and CIR boxing explicitly in code AND verify on a live client or unit test.

## 2. Banned Mixin & JVM Anti-Patterns (Never Re-Introduce)

- **No `@Inject(..., cancellable = true)` on tiny/hot primitive methods:** Never inject cancellable hooks into `SimpleBitStorage.get`, `LinearPalette.idFor`, `Level.getBlockState`, or methods invoked from our own interfaces (e.g. `nephritis$effectiveRange` must compute directly, never delegate back into a cancellable `@Inject` that boxes `CallbackInfoReturnable<Integer>`).
- **No `MethodHandle` / reflection in per-entity or per-block loops:** Defeats C2 inlining (`DirectMethodHandle$Holder.invokeSpecial`).
- **No writing default values into per-tick cleared collections:** Never call `fluidHeight.put(tag, 0.0D)` when dry (use `if (!fluidHeight.isEmpty()) fluidHeight.removeDouble(tag)`); keep `Sensing` `IntOpenHashSet` empty on single-target mobs via inline 1-slot cache.
- **No `Stream.empty()` redirect without terminal short-circuit:** Returning `Stream.empty()` from a `@Redirect` still runs `ReferencePipeline.noneMatch` / `anyMatch`. Short-circuit the terminal op directly (e.g. sentinel `Stream` + `@Redirect` on `noneMatch`).
- **No redundant `Arrays.fill` before native overwrite:** Only zero output buffers on the fallback path when native/JNI overwrites `[0..count-1]`.
- **No bloating `BlockBehaviour$BlockStateBase` for cached vanilla state:** `BlockStateBase.getFluidState()` is already a single cached `getfield`.
- **Capacity invariants:** Keep `JpsPathEngine.HOT_TRACKER_SLOTS >= max(NephritisConfig.*.goalFieldSlots)` so multi-target presets never thrash.
- **Lithium synergy priority:** Keep `EntityCubeCollisionMixin` and `EntityFluidSkipMixin` at `@Mixin(..., priority = 900)` (with `EntityForeignProbeMixin` at `2000`).
- **Multi-version guards:**
  - `ChunkMap$TrackedEntity.broadcast(Packet<?>)` only exists on `<= 1.21.8` (guard with `//? if <=1.21.8` and `require = 0`).
  - `Entity.move` `Stream.noneMatch` fire-check only exists on `< 1.21.5` (guard with `//? if <1.21.5`).
  - `ModFile.findResource(String[])` was removed in NeoForge `>= 1.21.10` (guard with `//? if neoforge && <=1.21.8`).

## 3. Mandatory Pre-Release Verification Gate

Before any commit or release tag:
1. `python bench/spark_audit.py --check-code` -> `PASS`.
2. `./gradlew.bat buildAllReleases :26.1.2-fabric:networkTest` -> all 8 MC versions (`1.20.1`, `1.21.1`, `1.21.4`, `1.21.5`, `1.21.8`, `1.21.10`, `1.21.11`, `26.1.2`) green.
3. Exact physics & parity checks: `WATER_PUSH_VERIFY` exact match, pathfinding `compare=ON` parity, water-TNT parity.
4. Spark A/B audit via `python bench/spark_audit.py <prev> <new>` showing zero unaddressed regressions.
5. Compatibility matrix (`Lithium`, `ModernFix`, `FerriteCore`, `Async` / forks, `Moonrise`, `C2ME`, `ScalableLux`) -> `0` errors, `neph_info=1`.
