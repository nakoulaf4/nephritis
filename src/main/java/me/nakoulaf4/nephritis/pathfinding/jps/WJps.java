package me.nakoulaf4.nephritis.pathfinding.jps;

public class WJps {
    static final double EPS = 1e-9;

    static final int FULL = 8;

    static int rank(int d) {
        return d == FULL ? 2 : d >= 0 && (d & 1) == 0 ? 1 : 0;
    }

    final CellCache cache;
    final NodeStore ns = new NodeStore();
    Config cfg;
    int sx, sy, sz, gx, gy, gz, reach;
    int rx, ry, rz;
    double hw;
    int maxScan = Integer.MAX_VALUE;
    long r2;
    public int expanded, generated;
    public long scanned;
    int best;
    double bestH;
    int startNode;

    int goalNode = -1;
    double goalG = Double.POSITIVE_INFINITY;
    boolean recordEdges, reopen;
    boolean keepCache;
    int lastEnd;
    long searchBase;

    double curG, limit;

    private final int[] card = new int[4];

    double jg;
    int jx, jz;

    double deadAcc;
    int deadX, deadZ;

    public WJps(Terrain terrain) {
        this.cache = new CellCache(terrain);
    }

    public WJps(Terrain terrain, boolean keepCache) {
        this(terrain);
        this.keepCache = keepCache;
    }

    public static final class Result {
        public long[] path = new long[0];
        public boolean reached;
        public double cost;
        public int expanded, generated;
        public long scanned, terrainCalls;
    }

    public Result search(int sx, int sy, int sz, int gx, int gy, int gz, Config cfg) {
        init(sx, sy, sz, gx, gy, gz, cfg);
        startNode = ns.findOrCreate(Pos.pack(sx, sy, sz));
        ns.g[startNode] = 0;
        ns.h[startNode] = rawH(sx, sy, sz);
        ns.f[startNode] = hw * ns.h[startNode];
        ns.dirIn[startNode] = -1;
        ns.heapPush(startNode);
        best = startNode;
        bestH = ns.h[startNode];
        if (inGoal(sx, sy, sz)) {
            goalNode = startNode;
            goalG = 0;
        }
        int goal = run();
        return build(goal);
    }

    void init(int sx, int sy, int sz, int gx, int gy, int gz, Config cfg) {
        this.cfg = cfg;
        this.sx = sx; this.sy = sy; this.sz = sz;
        if (cfg.rangeCenter != null) {
            this.rx = cfg.rangeCenter[0]; this.ry = cfg.rangeCenter[1]; this.rz = cfg.rangeCenter[2];
        } else {
            this.rx = sx; this.ry = sy; this.rz = sz;
        }
        this.gx = gx; this.gy = gy; this.gz = gz;
        configure(cfg);
        if (!keepCache) cache.clear();
        searchBase = cache.terrainCalls;
        ns.clear();
        goalNode = -1;
        goalG = Double.POSITIVE_INFINITY;
        expanded = 0;
        generated = 0;
        scanned = 0;
    }

    final void configure(Config cfg) {
        this.cfg = cfg;
        this.reach = cfg.reach;
        this.hw = Math.max(1.0, cfg.hWeight);
        int sl = cfg.scanLimit == Config.AUTO ? 1 : cfg.scanLimit;
        this.maxScan = sl <= 0 ? Integer.MAX_VALUE : sl;
        this.r2 = (long) (cfg.maxRange * cfg.maxRange);
        cache.configure(cfg);
    }

    public int cellAt(int x, int y, int z) {
        return cache.cell(x, y, z);
    }

    int run() {
        while (!ns.heapEmpty() && expanded < cfg.maxNodes) {
            if (goalNode >= 0 && ns.f[ns.heapPeek()] >= goalG - EPS) break;
            int u = ns.heapPop();
            ns.state[u] = 1;
            expanded++;
            long p = ns.pos[u];
            int ux = Pos.x(p), uy = Pos.y(p), uz = Pos.z(p);
            if (inGoal(ux, uy, uz)) {
                ns.state[u] = 2;
                continue;
            }
            expand(u, ux, uy, uz);
        }
        return goalNode;
    }

    double rawH(int x, int y, int z) {
        double h = Pos.h(gx - x, gy - y, gz - z) - reach;
        return h <= 0 ? 0 : h;
    }

    boolean inGoal(int x, int y, int z) {
        return Math.abs(x - gx) + Math.abs(y - gy) + Math.abs(z - gz) <= reach;
    }

    boolean inRange(int x, int y, int z) {
        long dx = x - rx, dy = y - ry, dz = z - rz;
        return dx * dx + dy * dy + dz * dz <= r2;
    }

    boolean nearRange(int x, int y, int z) {
        long ex = Math.abs(x - rx) + 1L, ez = Math.abs(z - rz) + 1L, dy = y - ry;
        return ex * ex + ez * ez + dy * dy > r2;
    }

    void expand(int u, int ux, int uy, int uz) {
        if (recordEdges) ns.eHead[u] = -1;
        int info = Nbhd.info(cache, ux, uy, uz);
        if (!Nbhd.plain(info) || nearRange(ux, uy, uz)) {
            unitExpand(u, ux, uy, uz);
            return;
        }
        int dIn = ns.dirIn[u];
        int blocked = Nbhd.blocked(info);

        int mask = dIn < 0 || dIn == FULL ? startMask(blocked) : Prune.succ(dIn, blocked);
        int t0 = cache.cell(ux, uy, uz);
        double gu = ns.g[u];
        curG = gu;
        if (cfg.lazy) {
            double ftop = ns.heapEmpty() ? ns.f[u] : ns.f[ns.heapPeek()];
            limit = Math.max(ns.f[u], ftop) + cfg.scanSlack;
        } else {
            limit = Double.POSITIVE_INFINITY;
        }
        for (int d = 0; d < 8; d++) {
            if ((mask >> d & 1) == 0) continue;
            if (jump(ux, uy, uz, d, t0)) relax(u, jx, uy, jz, gu + jg, d);
            else if (deadAcc > 0) terminal(u, d, deadX, uy, deadZ, deadAcc);
        }
    }

    void terminal(int u, int d, int x, int y, int z, double len) {
        double hr = rawH(x, y, z);
        boolean improves = hr < bestH - EPS;
        if (!recordEdges && !improves) return;
        int t = ns.findOrCreate(Pos.pack(x, y, z));
        double ng = ns.g[u] + len;
        if (recordEdges) ns.addEdge(u, t, len, d);
        if (ns.g[t] == Double.POSITIVE_INFINITY) {
            ns.g[t] = ng;
            ns.h[t] = hr;
            ns.f[t] = ng + hw * hr;
            ns.parent[t] = u;
            ns.dirIn[t] = (byte) d;
            ns.state[t] = 3;
            if (improves) {
                best = t;
                bestH = hr;
            }
        } else {
            relaxTo(u, t, x, y, z, ng, d);
        }
    }

    static int startMask(int blocked) {
        int m = 0;
        for (int d = 0; d < 8; d++) {
            if ((blocked >> d & 1) != 0) continue;
            if ((d & 1) != 0 && (blocked >> ((d + 7) & 7) & 1 | blocked >> ((d + 1) & 7) & 1) != 0) continue;
            m |= 1 << d;
        }
        return m;
    }

    void unitExpand(int u, int ux, int uy, int uz) {
        double gu = ns.g[u];
        final int up = cfg.maxStepUp, fall = cfg.maxFall;

        final int[] card = this.card;
        for (int k = 0; k < 4; k++) {
            int d = k << 1;
            card[k] = Moves.landing(cache, up, fall, ux, uy, uz, Moves.DX[d], Moves.DZ[d]);
        }
        for (int d = 0; d < 8; d++) {
            int yl;
            if ((d & 1) == 0) {
                yl = card[d >> 1];
                if (yl == Moves.NONE || yl == Moves.PIT) continue;
            } else {
                int dx = Moves.DX[d], dz = Moves.DZ[d];

                int ya = card[dx > 0 ? 0 : 2];
                if (ya == Moves.NONE || ya > uy) continue;
                int yb = card[dz > 0 ? 1 : 3];
                if (yb == Moves.NONE || yb > uy) continue;
                yl = Moves.landing(cache, up, fall, ux, uy, uz, dx, dz);
                if (!Moves.diagonalOk(cache, ux, uy, uz, dx, dz, yl, ya, yb)) continue;
            }
            int nx = ux + Moves.DX[d], nz = uz + Moves.DZ[d];
            if (!inRange(nx, yl, nz)) continue;
            relax(u, nx, yl, nz, gu + Moves.cost(cache, d, yl - uy, ux, yl, uz), d);
        }
    }

    static final int W_DEAD = 0, W_FOUND = 1, W_GOAL = 2, W_RANGE = 3;

    int wk;
    double wacc;

    private int pGm;
    private long pDy2;
    private double cStep;

    final int walk(int x, int y, int z, int d, int t0, double acc0, double add, double step) {
        final int dx = Moves.DX[d], dz = Moves.DZ[d];
        final int code = t0 + 2;
        final int tab = (d >> 1) << 10;
        final int stride = dx + (dz << 3);
        final int budget = maxScan;
        final boolean lazyOn = limit < Double.POSITIVE_INFINITY;
        final double slope = step + hw;
        final CellCache cc = cache;
        byte[] data = cc.data;
        short[] nb = cc.nb;
        int o = cc.blockOffset(x, y, z);
        int li = CellCache.local(x, y, z);
        int cx = x, cz = z, k = 0, nextLazy = lazyOn ? 1 : Integer.MAX_VALUE;
        double acc = acc0;
        while (true) {
            k++;
            int nx = cx + dx, nz = cz + dz;
            if ((((cx ^ nx) | (cz ^ nz)) & 8) != 0) {
                o = cc.blockOffset(nx, y, nz);
                data = cc.data;
                nb = cc.nb;
                li = CellCache.local(nx, y, nz);
            } else {
                li += stride;
            }
            int i = o + li;
            int c = data[i] & 0xFF;
            if (c == 0) c = cc.classify(i, nx, y, nz);
            if (c != code) {
                wk = k - 1;
                wacc = acc;
                return W_DEAD;
            }
            acc += step;
            long ex = nx - rx, ez = nz - rz;
            if (ex * ex + ez * ez + pDy2 > r2) {
                wk = k;
                wacc = acc;
                return W_RANGE;
            }
            if (pGm >= 0 && Math.abs(nx - gx) + Math.abs(nz - gz) <= pGm) {
                wk = k;
                wacc = acc;
                return W_GOAL;
            }
            long ax = Math.abs(ex) + 1, az = Math.abs(ez) + 1;
            if (k >= budget || ax * ax + az * az + pDy2 > r2) {
                wk = k;
                wacc = acc;
                return W_FOUND;
            }
            if (k >= nextLazy) {
                double f = add + acc + hw * rawH(nx, y, nz);
                if (f > limit) {
                    wk = k;
                    wacc = acc;
                    return W_FOUND;
                }
                nextLazy = k + 1 + (int) Math.min(1e9, (limit - f) / slope);
            }
            int v = nb[i];
            if (v == 0) {
                v = Nbhd.infoAt(cc, nx, y, nz, i);
                data = cc.data;
                nb = cc.nb;
            }
            if (Prune.CSTOP[tab | (v & 0x3FF)]) {
                wk = k;
                wacc = acc;
                return W_FOUND;
            }
            cx = nx;
            cz = nz;
        }
    }

    boolean jump(int x, int y, int z, int d, int t0) {
        final int dx = Moves.DX[d], dz = Moves.DZ[d];
        final double malus = cache.terrain().malus(t0 - 1);
        final double step = ((d & 1) != 0 ? Moves.SQRT2 : 1.0) + malus;
        deadAcc = 0;
        pGm = reach - Math.abs(y - gy);
        long ddy = y - ry;
        pDy2 = ddy * ddy;
        if ((d & 1) == 0) {
            int r = walk(x, y, z, d, t0, 0.0, curG, step);
            scanned += wk;
            if (r == W_DEAD) {
                if (wk > 0) {
                    deadAcc = wacc;
                    deadX = x + wk * dx;
                    deadZ = z + wk * dz;
                }
                return false;
            }
            if (r == W_RANGE) return false;
            return found(x + wk * dx, z + wk * dz, wacc);
        }
        cStep = 1.0 + malus;
        final int hd = (d + 7) & 7, vd = (d + 1) & 7;
        final int need = (1 << d) | (1 << hd) | (1 << vd);
        double acc = 0;
        int cx = x, cz = z, k = 0;
        while (true) {
            if ((Nbhd.blocked(Nbhd.info(cache, cx, y, cz)) & need) != 0) {
                deadAcc = acc;
                deadX = cx;
                deadZ = cz;
                return false;
            }
            int nx = cx + dx, nz = cz + dz;
            acc += step;
            scanned++;
            if (!inRange(nx, y, nz)) return false;
            if (inGoal(nx, y, nz)) return found(nx, nz, acc);

            if (++k >= maxScan || nearRange(nx, y, nz) || curG + acc + hw * rawH(nx, y, nz) > limit) return found(nx, nz, acc);
            int inf = Nbhd.info(cache, nx, y, nz);
            if (!Nbhd.plain(inf)
                    || (Prune.succ(d, Nbhd.blocked(inf)) & ~Prune.NATURAL[d]) != 0
                    || detect(nx, y, nz, hd, t0, curG + acc)
                    || detect(nx, y, nz, vd, t0, curG + acc)) {
                return found(nx, nz, acc);
            }
            cx = nx;
            cz = nz;
        }
    }

    private boolean found(int x, int z, double acc) {
        jx = x;
        jz = z;
        jg = acc;
        return true;
    }

    private boolean detect(int x, int y, int z, int d, int t0, double gCell) {
        int r = walk(x, y, z, d, t0, gCell, 0.0, cStep);
        scanned += wk;
        return r == W_FOUND || r == W_GOAL;
    }

    void relax(int u, int x, int y, int z, double ng, int d) {
        int v = ns.findOrCreate(Pos.pack(x, y, z));
        if (recordEdges) ns.addEdge(u, v, ng - ns.g[u], d);
        relaxTo(u, v, x, y, z, ng, d);
    }

    void relaxTo(int u, int v, int x, int y, int z, double ng, int d) {
        double og = ns.g[v];
        boolean better = ng < og - EPS;
        int st = ns.state[v];
        if ((st == 1 || st == 2) && (!reopen || !better)) return;
        boolean fresh = og == Double.POSITIVE_INFINITY;

        if (y != Pos.y(ns.pos[u])) d = FULL;
        if (!(better || (ng <= og + EPS && rank(d) > rank(ns.dirIn[v])))) return;
        ns.state[v] = 0;
        double hr;
        if (fresh) {
            hr = rawH(x, y, z);
            ns.h[v] = hr;
            generated++;
        } else {
            hr = ns.h[v];
        }
        ns.g[v] = Math.min(ng, og);
        ns.f[v] = ns.g[v] + hw * hr;
        ns.parent[v] = u;
        ns.dirIn[v] = (byte) d;
        if (ns.heapPos[v] >= 0) ns.heapDecrease(v);
        else ns.heapPush(v);
        if (hr < bestH - EPS || (hr <= bestH + EPS && ns.g[v] < ns.g[best])) {
            best = v;
            bestH = hr;
        }
        if (ns.g[v] < goalG - EPS && inGoal(x, y, z)) {
            goalNode = v;
            goalG = ns.g[v];
        }
    }

    Result build(int goal) {
        int end = goal >= 0 ? goal : best;
        lastEnd = end;
        Result r = new Result();
        r.reached = goal >= 0;
        r.cost = ns.g[end] - ns.g[startNode];
        r.expanded = expanded;
        r.generated = generated;
        r.scanned = scanned;
        r.terrainCalls = cache.terrainCalls - searchBase;
        r.path = extract(ns, end, cfg.expandPath);
        return r;
    }

    static long[] extract(NodeStore ns, int end, boolean expand) {
        int n = 0, steps = 0;
        for (int v = end; v != NodeStore.NIL; v = ns.parent[v]) {
            n++;
            int q = ns.parent[v];
            if (q != NodeStore.NIL) {
                steps += Math.max(Math.abs(Pos.x(ns.pos[v]) - Pos.x(ns.pos[q])), Math.abs(Pos.z(ns.pos[v]) - Pos.z(ns.pos[q])));
            }
        }
        long[] out = new long[expand ? steps + 1 : n];
        int w = out.length - 1;
        for (int v = end; v != NodeStore.NIL; v = ns.parent[v]) {
            int q = ns.parent[v];
            long pv = ns.pos[v];
            if (q == NodeStore.NIL) {
                out[w--] = pv;
                continue;
            }
            if (!expand) {
                out[w--] = pv;
                continue;
            }
            long pq = ns.pos[q];
            int xv = Pos.x(pv), yv = Pos.y(pv), zv = Pos.z(pv);
            int sdx = Integer.signum(xv - Pos.x(pq)), sdz = Integer.signum(zv - Pos.z(pq));
            int k = Math.max(Math.abs(xv - Pos.x(pq)), Math.abs(zv - Pos.z(pq)));
            for (int i = 0; i < k; i++) out[w--] = Pos.pack(xv - i * sdx, yv, zv - i * sdz);
        }
        return out;
    }
}
