package me.nakoulaf4.nephritis.pathfinding.jps;

public final class SharedSearch implements ChangeLog.Sink {

    public static final int MAX_BLOCKS = 4096;
    public static final int INVAL_RADIUS = 2;

    private final Terrain terrain;
    private final WJps jps;
    private ChangeLog log;
    private long cursor;
    private long born;
    private int lastStepUp = -1, lastJump16 = -1;
    private boolean stale;

    private long epoch;
    private long restartEpoch;

    private CellCache cachedSnapshot;
    private long cachedSnapshotEpoch = Long.MIN_VALUE;
    private int cachedSnapshotVersion = -1;

    public int maxBlocks = MAX_BLOCKS;

    public long lastUse;

    public int resets;

    public int invalidations;

    public SharedSearch(Terrain terrain) {
        this.terrain = terrain;
        this.jps = new WJps(terrain, true);
    }

    public void open(ChangeLog log, long now, long ttl) {
        long head = log.head();
        if (this.log != log) {
            this.log = log;
            restart(now);
        } else if (stale || now - born > ttl || now < born) {
            restart(now);
        } else if (head != cursor && !log.replay(cursor, this)) {
            restart(now);
        }
        cursor = head;
        if (jps.cache.blockCount() > maxBlocks) restart(now);
        lastUse = now;
    }

    public WJps.Result search(int sx, int sy, int sz, int gx, int gy, int gz, Config cfg) {
        syncLimits(cfg);
        return jps.search(sx, sy, sz, gx, gy, gz, cfg);
    }

    public void buildGoalField(GoalField field, int gx, int gy, int gz, Config cfg, int radius, int maxNodes) {
        syncLimits(cfg);
        field.build(jps.cache, gx, gy, gz, cfg, radius, maxNodes);
    }

    public void buildPartialGoalField(GoalField field, int gx, int gy, int gz, int bx, int by, int bz,
                                      Config cfg, int radius, int maxNodes) {
        syncLimits(cfg);
        field.buildPartial(jps.cache, gx, gy, gz, bx, by, bz, cfg, radius, maxNodes);
    }

    private void syncLimits(Config cfg) {

        if (cfg.maxStepUp != lastStepUp || cfg.jump16 != lastJump16) {
            if (lastStepUp != -1) restart(born);
            lastStepUp = cfg.maxStepUp;
            lastJump16 = cfg.jump16;
        }
    }

    public int cellAt(int x, int y, int z) {
        return jps.cellAt(x, y, z);
    }

    public int cellIfCached(int x, int y, int z) {
        return jps.cache.cellIfCached(x, y, z);
    }

    public WJps searcher() {
        return jps;
    }

    public long epoch() {
        return epoch;
    }

    public long restartEpoch() {
        return restartEpoch;
    }

    public void distrust() {
        stale = true;
        cachedSnapshot = null;
        epoch++;
        restartEpoch++;
    }

    public int blocks() {
        return jps.cache.blockCount();
    }

    public CellCache snapshot() {
        int ver = jps.cache.version();
        if (cachedSnapshot != null && cachedSnapshotEpoch == epoch && cachedSnapshotVersion == ver) {
            return cachedSnapshot.shallowView();
        }
        CellCache snap = jps.cache.snapshot();
        cachedSnapshot = snap;
        cachedSnapshotEpoch = epoch;
        cachedSnapshotVersion = ver;
        return snap.shallowView();
    }

    public CellCache snapshot(int gx, int gy, int gz, int radius) {
        int ver = jps.cache.version();
        if (cachedSnapshot != null && cachedSnapshotEpoch == epoch && cachedSnapshotVersion == ver) {
            return cachedSnapshot.shallowView();
        }
        if (jps.cache.blockCount() > 512) {
            return jps.cache.snapshot(gx, gy, gz, radius);
        }
        CellCache snap = jps.cache.snapshot();
        cachedSnapshot = snap;
        cachedSnapshotEpoch = epoch;
        cachedSnapshotVersion = ver;
        return snap.shallowView();
    }

    private void restart(long now) {
        if (jps.cache.blockCount() > 0) resets++;
        jps.cache.clear();
        terrain.forgetClasses();
        cachedSnapshot = null;
        born = now;
        stale = false;
        epoch++;
        restartEpoch++;
    }

    @Override
    public void block(int x, int y, int z) {
        if (!jps.cache.touches(x, y, z, INVAL_RADIUS)) return;
        jps.cache.invalidate(x, y, z, INVAL_RADIUS);
        invalidations++;
        epoch++;
    }

    @Override
    public void chunk(int minX, int minZ) {
        if (jps.cache.invalidateChunk(minX, minZ, INVAL_RADIUS)) {
            invalidations++;
            epoch++;
        }
    }
}
