# Pathfinding Architecture

Nephritis replaces vanilla `PathFinder`'s A* search for walking mobs (`WalkNodeEvaluator`) while keeping vanilla's own block classification and movement rules. Any non-walking evaluator (flying, swimming, amphibious, modded subclasses), multi-target query, or step height >= 2.0 is declined directly back to vanilla.

## Pipeline

1. **Block Classification (`JpsTerrain` + `CellCache`)**
   - Every cell is classified through vanilla `WalkNodeEvaluator` (`getBlockPathType` on `1.20.1`, `getPathTypeOfMob`/`getPathType` with `PathfindingContext` on `1.21.1+`) and priced with the mob's malus table.
   - Mobs that share an identical movement fingerprint (malus table, door/float/fence flags, bounding-box dimensions, step height, and rail context) share a single packed `CellCache` backed by 4x4x4 blocks (2 bytes per cell).
   - `LevelChunkPathChangeMixin` and chunk load/unload listeners append edits into a per-level `ChangeLog`. Before serving a request, the cache replays only changed coordinates and evicts their cached cells.

2. **Weighted Jump-Point Search (`WJps`)**
   - Runs weighted JPS with configurable heuristic weight (`1.50` default) and flat-floor path smoothing (`PathSmoother`).
   - Exact per-tick `(start, target, reach)` results are memoized per shared search key.

3. **Shared Crowd `GoalField` (Full & Partial)**
   - When multiple mobs of the same kind request paths to the same target, Nephritis builds a reverse shortest-path tree (`GoalField`) rooted at the target (up to `goalFieldMaxNodes`, default `2500`).
   - Subsequent mobs in the same crowd extract their full path in O(path length) parent-pointer hops instead of running independent A*/JPS searches.
   - If the target itself is enclosed or unreachable (for example, a villager behind walls or in a cage), Nephritis seeds a **partial `GoalField`** from the best reachable boundary cell found by the first search so the rest of the crowd reuses that tree too.
   - Each mob kind retains an LRU ring of `goalFieldSlots` fields (default `16`) so a pacing or wandering target does not thrash cached fields.

4. **Off-Thread Async `GoalField` + Guaranteed Sync Fallback**
   - Building a `GoalField` takes a copy-on-read immutable snapshot of the shared `CellCache` (`CellCache.snapshot()`). Worker threads (`AsyncGoalFieldWorker`, 1–2 bounded daemon threads) **never** touch Minecraft `Level`, `LevelChunk`, `BlockState`, or `Mob` objects.
   - Completed fields are delivered back to the server thread via a lock-free `ConcurrentLinkedQueue` and verified against the cache's invalidation `epoch` before installation; stale fields from modified terrain are discarded automatically.
   - If a snapshot misses too many unclassified cells (`SnapshotMiss`), the worker queue is full, or the worker encounters any error, the request falls back immediately to synchronous execution on the server thread (which warms the cache for the next async build). Three worker errors auto-disable async mode until re-enabled.

## Safety Nets

- **Error circuit breaker:** Three unexpected exceptions in `JpsPathEngine` disable the engine automatically and hand all requests back to vanilla until `/nephritis pathfinding reset`.
- **Vanilla oracle (`/nephritis pathfinding verify on`):** Walks every produced path step-by-step through vanilla `WalkNodeEvaluator#getNeighbors` and falls back to vanilla if any step disagrees.
