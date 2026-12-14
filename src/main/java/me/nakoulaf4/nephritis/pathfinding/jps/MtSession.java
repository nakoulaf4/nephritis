package me.nakoulaf4.nephritis.pathfinding.jps;

import java.util.Arrays;

public final class MtSession extends WJps {

    public static final int INVAL = 3;
    private static final int MAX_DIRTY = 256;

    private boolean hasTree;
    private int[] chain = new int[64];
    private int chainLen;
    private int epoch;
    private int[] dirty = new int[48];
    private int dirtyCount;
    private boolean dirtyAll;
    private int lastStepUp = -1, lastMaxFall = -1, lastJump16 = -1;
    private int[] stack = new int[256];
    private int[] kept = new int[256];
    private int keptCount;

    public static final double RANGE_FACTOR = 1.5;
    private final Config eff = new Config();

    public int[] rangeCenter() {
        return new int[] {rx, ry, rz};
    }

    public boolean lastIncremental;
    public int lastRetained;

    public MtSession(Terrain terrain) {
        super(terrain);
        recordEdges = true;
        reopen = true;
        keepCache = true;
    }

    public void notifyChange(int x, int y, int z) {
        if (!cache.touches(x, y, z, INVAL)) return;
        if (dirtyCount >= MAX_DIRTY * 3) {
            dirtyAll = true;
            return;
        }
        if (dirtyCount + 3 > dirty.length) dirty = Arrays.copyOf(dirty, dirty.length * 2);
        dirty[dirtyCount++] = x;
        dirty[dirtyCount++] = y;
        dirty[dirtyCount++] = z;
    }

    public void notifyChunk(int minX, int minZ) {
        if (cache.touchesChunk(minX, minZ, INVAL)) reset();
    }

    public void reset() {
        hasTree = false;
        dirtyCount = 0;
        dirtyAll = false;
        cache.clear();
    }

    public Result replan(int sx, int sy, int sz, int gx, int gy, int gz, Config cfg) {
        boolean ok = hasTree && cfg.maxStepUp == lastStepUp && cfg.maxFall == lastMaxFall && cfg.jump16 == lastJump16
                && ns.size <= (long) cfg.maxNodes * 6 + 4096;
        if (cfg.maxStepUp != lastStepUp || cfg.jump16 != lastJump16) cache.clear();
        if (dirtyAll) {
            cache.clear();
            ok = false;
            dirtyAll = false;
            dirtyCount = 0;
        }
        for (int i = 0; i < dirtyCount; i += 3) {
            int x = dirty[i], y = dirty[i + 1], z = dirty[i + 2];
            if (cache.touches(x, y, z, INVAL)) ok = false;
            cache.invalidate(x, y, z, INVAL);
        }
        dirtyCount = 0;

        eff.copyFrom(cfg);
        eff.rangeCenter = null;
        eff.maxRange = cfg.maxRange * RANGE_FACTOR;
        long ddx = sx - rx, ddy = sy - ry, ddz = sz - rz;
        double drift = cfg.maxRange * (RANGE_FACTOR - 1);
        if (ok && ddx * ddx + ddy * ddy + ddz * ddz > drift * drift) ok = false;

        long callsBase = cache.terrainCalls;
        int root = ok ? reroot(sx, sy, sz) : -1;
        lastStepUp = cfg.maxStepUp;
        lastMaxFall = cfg.maxFall;
        lastJump16 = cfg.jump16;
        Result r;
        if (root < 0) {
            lastIncremental = false;
            lastRetained = 0;
            r = search(sx, sy, sz, gx, gy, gz, eff);
        } else {
            lastIncremental = true;
            r = incremental(root, gx, gy, gz, eff);
        }
        captureChain(lastEnd);
        hasTree = true;
        r.terrainCalls = cache.terrainCalls - callsBase;
        return r;
    }

    private Result incremental(int root, int gx, int gy, int gz, Config cfg) {
        this.gx = gx;
        this.gy = gy;
        this.gz = gz;
        configure(cfg);
        expanded = 0;
        generated = 0;
        scanned = 0;
        goalNode = -1;
        goalG = Double.POSITIVE_INFINITY;
        startNode = root;

        retain(root);
        ns.heapClear();
        for (int i = 0; i < ns.size; i++) {
            if (ns.mark[i] != epoch) ns.resetNode(i);
        }
        double base = ns.g[root];
        ns.parent[root] = NodeStore.NIL;
        ns.dirIn[root] = -1;
        ns.state[root] = 0;
        best = root;
        bestH = Double.MAX_VALUE;
        for (int i = 0; i < keptCount; i++) {
            int n = kept[i];
            ns.g[n] -= base;
            if (ns.state[n] >= 2) ns.state[n] = 0;
            long p = ns.pos[n];
            int x = Pos.x(p), y = Pos.y(p), z = Pos.z(p);
            double h = rawH(x, y, z);
            ns.h[n] = h;
            ns.f[n] = ns.g[n] + hw * h;
            if (h < bestH - EPS || (h <= bestH + EPS && ns.g[n] < ns.g[best])) {
                best = n;
                bestH = h;
            }
            if (ns.g[n] < goalG - EPS && inGoal(x, y, z)) {
                goalNode = n;
                goalG = ns.g[n];
            }
        }
        for (int i = 0; i < keptCount; i++) {
            if (ns.state[kept[i]] == 0) ns.heapPush(kept[i]);
        }

        for (int i = 0; i < keptCount; i++) {
            int u = kept[i];
            if (ns.state[u] != 1) continue;
            double gu = ns.g[u];
            for (int e = ns.eHead[u]; e >= 0; e = ns.eNext[e]) {
                int v = ns.eTo[e];
                if (ns.mark[v] == epoch) continue;
                long pv = ns.pos[v];
                relaxTo(u, v, Pos.x(pv), Pos.y(pv), Pos.z(pv), gu + ns.eCost[e], ns.eDir[e]);
            }
        }
        insertGoalOnEdges();
        int goal = run();
        lastRetained = keptCount;
        return build(goal);
    }

    private void retain(int root) {
        epoch++;
        keptCount = 0;
        int sp = 0;
        stack[sp++] = root;
        ns.mark[root] = epoch;
        while (sp > 0) {
            int u = stack[--sp];
            if (keptCount == kept.length) kept = Arrays.copyOf(kept, keptCount * 2);
            kept[keptCount++] = u;
            for (int e = ns.eHead[u]; e >= 0; e = ns.eNext[e]) {
                int v = ns.eTo[e];
                if (ns.mark[v] != epoch && ns.parent[v] == u) {
                    ns.mark[v] = epoch;
                    if (sp == stack.length) stack = Arrays.copyOf(stack, sp * 2);
                    stack[sp++] = v;
                }
            }
        }
    }

    private void insertGoalOnEdges() {
        for (int i = 0; i < keptCount; i++) {
            int u = kept[i];
            if (ns.state[u] != 1) continue;
            long pu = ns.pos[u];
            int ux = Pos.x(pu), uy = Pos.y(pu), uz = Pos.z(pu);
            int rr = reach - Math.abs(uy - gy);
            if (rr < 0) continue;
            double gu = ns.g[u];
            for (int e = ns.eHead[u]; e >= 0; e = ns.eNext[e]) {
                int v = ns.eTo[e];
                long pv = ns.pos[v];
                if (Pos.y(pv) != uy) continue;
                int k = Math.max(Math.abs(Pos.x(pv) - ux), Math.abs(Pos.z(pv) - uz));
                if (k < 2) continue;
                int d = ns.eDir[e];
                int dx = Moves.DX[d], dz = Moves.DZ[d];
                double per = ns.eCost[e] / k;

                if (Math.abs(gx - ux) <= k + rr && Math.abs(gz - uz) <= k + rr) {
                    for (int t = 1; t < k; t++) {
                        if (Math.abs(ux + t * dx - gx) + Math.abs(uz + t * dz - gz) <= rr) {
                            insertAt(u, ux, uy, uz, d, t, per, gu);
                            break;
                        }
                    }
                }

                if ((d & 1) != 0) {
                    for (int r = -rr; r <= rr; r++) {
                        int tz = (gz + r - uz) * dz;
                        if (tz >= 1 && tz < k) insertAt(u, ux, uy, uz, d, tz, per, gu);
                        int tx = (gx + r - ux) * dx;
                        if (tx >= 1 && tx < k) insertAt(u, ux, uy, uz, d, tx, per, gu);
                    }
                }
            }
        }
    }

    private void insertAt(int u, int ux, int uy, int uz, int d, int t, double per, double gu) {
        int cx = ux + t * Moves.DX[d], cz = uz + t * Moves.DZ[d];
        int w = ns.findOrCreate(Pos.pack(cx, uy, cz));
        ns.addEdge(u, w, per * t, d);
        relaxTo(u, w, cx, uy, cz, gu + per * t, d);
    }

    private int reroot(int sx, int sy, int sz) {
        int r = ns.find(Pos.pack(sx, sy, sz));
        if (r >= 0 && ns.g[r] < Double.POSITIVE_INFINITY) return r;
        for (int i = 0; i + 1 < chainLen; i++) {
            int a = chain[i], b = chain[i + 1];
            long pa = ns.pos[a], pb = ns.pos[b];
            int ax = Pos.x(pa), az = Pos.z(pa);
            int k = Math.max(Math.abs(Pos.x(pb) - ax), Math.abs(Pos.z(pb) - az));
            if (k < 2 || Pos.y(pa) != sy || Pos.y(pb) != sy) continue;
            int d = ns.dirIn[b];
            if (d < 0 || d > 7) continue;
            int dx = Moves.DX[d], dz = Moves.DZ[d];
            int t = dx != 0 ? (sx - ax) * dx : (sz - az) * dz;
            if (t <= 0 || t >= k || sx != ax + t * dx || sz != az + t * dz) continue;
            r = ns.findOrCreate(Pos.pack(sx, sy, sz));
            ns.g[r] = ns.g[a] + (ns.g[b] - ns.g[a]) / k * t;
            ns.state[r] = 1;
            ns.parent[r] = a;
            ns.dirIn[r] = (byte) d;
            ns.eHead[r] = -1;
            ns.addEdge(r, b, ns.g[b] - ns.g[r], d);
            ns.parent[b] = r;
            return r;
        }
        return -1;
    }

    private void captureChain(int end) {
        int n = 0;
        for (int v = end; v != NodeStore.NIL; v = ns.parent[v]) n++;
        if (n > chain.length) chain = new int[n * 2];
        chainLen = n;
        int w = n - 1;
        for (int v = end; v != NodeStore.NIL; v = ns.parent[v]) chain[w--] = v;
    }
}
