package me.nakoulaf4.nephritis.pathfinding.jps;

public final class GoalField {
    private static final double EPS = 1e-9;

    public static final int MAX_FIELD_FALL = 6;
    private static final double SHELL_TOL = 0.05;
    private static final int MAX_SHELL_RADIUS = 6;

    private final NodeStore ns = new NodeStore();
    public long epoch = Long.MIN_VALUE;
    public long restartEpoch = Long.MIN_VALUE;
    public Object sectionStamp;
    public long targetKey;
    public long rulesKey;
    public int gx, gy, gz;
    public int reach;
    public int radius;
    public int expanded;
    public long terrainCalls;
    public long lastUse;
    public boolean empty;
    public boolean partial;
    public double bestH;

    public void build(CellCache cache, int gx, int gy, int gz, Config cfg, int radius, int maxNodes) {
        initBuild(cache, gx, gy, gz, cfg, radius, false, 0.0);
        long baseTerrainCalls = cache.terrainCalls;

        final int minY = Math.max(cache.minY(), gy - radius);
        final int maxY = Math.min(cache.maxY(), gy + radius);
        final int minX = gx - radius, maxX = gx + radius;
        final int minZ = gz - radius, maxZ = gz + radius;

        final int r = cfg.reach;
        for (int dy = -r; dy <= r; dy++) {
            int y = gy + dy;
            if (y < minY || y > maxY) continue;
            int remY = r - Math.abs(dy);
            for (int dx = -remY; dx <= remY; dx++) {
                int x = gx + dx;
                if (x < minX || x > maxX) continue;
                int remZ = remY - Math.abs(dx);
                for (int dz = -remZ; dz <= remZ; dz++) {
                    int z = gz + dz;
                    if (z < minZ || z > maxZ) continue;
                    seed(cache, x, y, z);
                }
            }
        }

        expandReverse(cache, cfg, minX, maxX, minY, maxY, minZ, maxZ, radius, maxNodes, baseTerrainCalls);
    }

    public void buildPartial(CellCache cache, int gx, int gy, int gz, int bx, int by, int bz,
                             Config cfg, int radius, int maxNodes) {
        double targetH = Pos.h(gx - bx, gy - by, gz - bz);
        initBuild(cache, gx, gy, gz, cfg, radius, true, targetH);
        long baseTerrainCalls = cache.terrainCalls;

        final int minY = Math.max(cache.minY(), gy - radius);
        final int maxY = Math.min(cache.maxY(), gy + radius);
        final int minX = gx - radius, maxX = gx + radius;
        final int minZ = gz - radius, maxZ = gz + radius;

        if (bx >= minX && bx <= maxX && by >= minY && by <= maxY && bz >= minZ && bz <= maxZ) {
            seed(cache, bx, by, bz);
        }

        int shellR = Math.min((int) Math.ceil(targetH) + 1, MAX_SHELL_RADIUS);
        int sy0 = Math.max(minY, by - 1);
        int sy1 = Math.min(maxY, by + 1);
        int reach = cfg.reach;
        double hMin = targetH - SHELL_TOL;
        double hMax = targetH + SHELL_TOL;
        for (int y = sy0; y <= sy1; y++) {
            for (int dx = -shellR; dx <= shellR; dx++) {
                int x = gx + dx;
                if (x < minX || x > maxX) continue;
                for (int dz = -shellR; dz <= shellR; dz++) {
                    int z = gz + dz;
                    if (z < minZ || z > maxZ) continue;
                    if (Math.abs(dx) + Math.abs(y - gy) + Math.abs(dz) <= reach) continue;
                    double h = Pos.h(dx, gy - y, dz);
                    if (h < hMin || h > hMax) continue;
                    seed(cache, x, y, z);
                }
            }
        }

        expandReverse(cache, cfg, minX, maxX, minY, maxY, minZ, maxZ, radius, maxNodes, baseTerrainCalls);
    }

    private void initBuild(CellCache cache, int gx, int gy, int gz, Config cfg, int radius,
                           boolean partial, double bestH) {
        this.gx = gx;
        this.gy = gy;
        this.gz = gz;
        this.reach = cfg.reach;
        this.radius = radius;
        this.expanded = 0;
        this.empty = false;
        this.partial = partial;
        this.bestH = bestH;
        cache.configure(cfg);
        ns.clear();
    }

    private void seed(CellCache cache, int x, int y, int z) {
        int c;
        try {
            c = cache.cell(x, y, z);
        } catch (CellCache.SnapshotMiss miss) {
            if (x == gx && y == gy && z == gz) throw miss;
            return;
        }
        if (c <= 0) return;
        int node = ns.findOrCreate(Pos.pack(x, y, z));
        if (ns.g[node] == 0.0) return;
        ns.g[node] = 0.0;
        ns.f[node] = 0.0;
        ns.parent[node] = NodeStore.NIL;
        ns.heapPush(node);
    }

    private void expandReverse(CellCache cache, Config cfg,
                               int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                               int radius, int maxNodes, long baseTerrainCalls) {
        if (ns.heapEmpty()) {
            if (cache.isReadOnly()) throw CellCache.SnapshotMiss.INSTANCE;
            this.empty = true;
            this.terrainCalls = cache.terrainCalls - baseTerrainCalls;
            return;
        }

        final boolean readOnly = cache.isReadOnly();
        final long r2 = (long) radius * radius;
        final Terrain terrain = cache.terrain();
        final int stepUp = cfg.maxStepUp;
        final int fallLimit = Math.min(cfg.maxFall, MAX_FIELD_FALL);
        int missedInner = 0;

        while (!ns.heapEmpty() && expanded < maxNodes) {
            int v = ns.heapPop();
            ns.state[v] = 1;
            expanded++;

            long vp = ns.pos[v];
            int vx = Pos.x(vp), vy = Pos.y(vp), vz = Pos.z(vp);
            double gv = ns.g[v];
            int cellV;
            try {
                cellV = cache.cell(vx, vy, vz);
            } catch (CellCache.SnapshotMiss miss) {
                missedInner++;
                continue;
            }
            if (cellV <= 0) continue;
            double malusV = terrain.malus(cellV - 1);

            int stepDownMax = 0;
            try {
                while (stepDownMax < stepUp && vy - 1 - stepDownMax >= minY
                    && cache.cell(vx, vy - 1 - stepDownMax, vz) == Terrain.BLOCKED) {
                    stepDownMax++;
                }
            } catch (CellCache.SnapshotMiss ignored) {

            }

            int fallMax = 0;
            try {
                while (fallMax < fallLimit && vy + 1 + fallMax <= maxY
                    && cache.cell(vx, vy + 1 + fallMax, vz) == Terrain.OPEN) {
                    fallMax++;
                }
            } catch (CellCache.SnapshotMiss ignored) {

            }

            int descendMax = 0;
            if (fallMax == 0) {
                try {
                    int probeY = vy + 1;
                    while (probeY <= maxY) {
                        int above = cache.cell(vx, probeY, vz);
                        if (above <= 0 || (terrain.flags(above - 1) & Terrain.FLAG_DESCEND) == 0) break;
                        descendMax++;
                        probeY++;
                    }
                } catch (CellCache.SnapshotMiss ignored) {

                }
            }

            for (int d = 0; d < 8; d++) {
                int ux = vx - Moves.DX[d];
                int uz = vz - Moves.DZ[d];
                if (ux < minX || ux > maxX || uz < minZ || uz > maxZ) continue;
                long dxG = ux - gx, dzG = uz - gz;
                long h2G = dxG * dxG + dzG * dzG;
                if (h2G > r2) continue;

                missedInner += relaxPred(cache, cfg, v, vy, gv, malusV, ux, vy, uz, d, h2G, r2);

                for (int k = 1; k <= stepDownMax; k++) {
                    int uy = vy - k;
                    if (uy >= minY) {
                        missedInner += relaxPred(cache, cfg, v, vy, gv, malusV, ux, uy, uz, d, h2G, r2);
                    }
                }

                for (int k = 1; k <= fallMax; k++) {
                    int uy = vy + k;
                    if (uy <= maxY) {
                        missedInner += relaxPred(cache, cfg, v, vy, gv, malusV, ux, uy, uz, d, h2G, r2);
                    }
                }

                for (int k = 1; k <= descendMax; k++) {
                    int uy = vy + k;
                    if (uy <= maxY) {
                        missedInner += relaxPred(cache, cfg, v, vy, gv, malusV, ux, uy, uz, d, h2G, r2);
                    }
                }
            }
        }

        if (readOnly) {
            int maxAllowedMisses = expanded >= 256 ? Math.max(32, expanded >>> 3) : 32;
            if (expanded < 24 || missedInner > maxAllowedMisses) {
                throw CellCache.SnapshotMiss.INSTANCE;
            }
        }
        this.terrainCalls = cache.terrainCalls - baseTerrainCalls;
    }

    private int relaxPred(CellCache cache, Config cfg, int v, int vy, double gv, double malusV,
                          int ux, int uy, int uz, int d, long h2G, long r2) {
        long dyG = uy - gy;
        if (h2G + dyG * dyG > r2) return 0;
        try {
            if (cache.cell(ux, uy, uz) <= 0) return 0;
            if (Moves.move(cache, cfg, ux, uy, uz, d) != vy) return 0;
        } catch (CellCache.SnapshotMiss miss) {
            return h2G <= 256 ? 1 : 0;
        }

        double ng = gv + Moves.length(d, vy - uy) + malusV;
        int u = ns.findOrCreate(Pos.pack(ux, uy, uz));
        if (ns.state[u] == 1) return 0;
        if (ng < ns.g[u] - EPS) {
            ns.g[u] = ng;
            ns.f[u] = ng;
            ns.parent[u] = v;
            if (ns.heapPos[u] >= 0) ns.heapDecrease(u);
            else ns.heapPush(u);
        }
        return 0;
    }

    public WJps.Result extract(int sx, int sy, int sz, double maxRange, int maxSteps) {
        if (empty) return null;
        if (partial && Pos.h(gx - sx, gy - sy, gz - sz) < bestH - SHELL_TOL) {
            return null;
        }
        int start = ns.find(Pos.pack(sx, sy, sz));
        if (start < 0 || ns.state[start] != 1) return null;

        long r2 = (long) (maxRange * maxRange);
        int steps = 0;
        int limit = maxSteps + 1;
        for (int cur = start; cur != NodeStore.NIL; cur = ns.parent[cur]) {
            long p = ns.pos[cur];
            long dx = Pos.x(p) - sx, dy = Pos.y(p) - sy, dz = Pos.z(p) - sz;
            if (dx * dx + dy * dy + dz * dz > r2) return null;
            if (++steps > limit) return null;
        }

        long[] path = new long[steps];
        int i = 0;
        for (int cur = start; cur != NodeStore.NIL; cur = ns.parent[cur]) {
            path[i++] = ns.pos[cur];
        }

        WJps.Result r = new WJps.Result();
        r.path = path;
        r.reached = !partial;
        r.cost = ns.g[start];
        return r;
    }

    public void invalidate() {
        epoch = Long.MIN_VALUE;
        restartEpoch = Long.MIN_VALUE;
        sectionStamp = null;
        empty = false;
        partial = false;
        bestH = 0.0;
        expanded = 0;
        ns.clear();
    }
}
