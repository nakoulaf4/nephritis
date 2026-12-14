package me.nakoulaf4.nephritis.pathfinding.jps;

import java.util.Arrays;

public final class NodeStore {
    public static final int NIL = -1;

    private long[] hkeys = new long[1024];
    private int[] hvals = new int[1024];
    private int hmask = 1023;

    public int size;
    public long[] pos = new long[512];
    public double[] g = new double[512];
    public double[] f = new double[512];
    public double[] h = new double[512];
    public int[] parent = new int[512];
    public byte[] dirIn = new byte[512];
    public byte[] state = new byte[512];
    public int[] heapPos = new int[512];

    public int[] eHead = new int[512];
    public int[] eNext = new int[1024];
    public int[] eTo = new int[1024];
    public double[] eCost = new double[1024];
    public byte[] eDir = new byte[1024];
    public int eCount;
    public int[] mark = new int[512];

    private int[] heap = new int[512];
    public int heapSize;

    public NodeStore() {
        Arrays.fill(hvals, -1);
    }

    public void clear() {
        Arrays.fill(hvals, -1);
        size = 0;
        heapSize = 0;
        eCount = 0;
    }

    public void addEdge(int u, int v, double cost, int dir) {
        if (eCount == eTo.length) {
            int n = eTo.length * 2;
            eNext = Arrays.copyOf(eNext, n);
            eTo = Arrays.copyOf(eTo, n);
            eCost = Arrays.copyOf(eCost, n);
            eDir = Arrays.copyOf(eDir, n);
        }
        int e = eCount++;
        eTo[e] = v;
        eCost[e] = cost;
        eDir[e] = (byte) dir;
        eNext[e] = eHead[u];
        eHead[u] = e;
    }

    public void resetNode(int i) {
        g[i] = Double.POSITIVE_INFINITY;
        f[i] = Double.POSITIVE_INFINITY;
        h[i] = 0;
        parent[i] = NIL;
        dirIn[i] = -1;
        state[i] = 0;
        heapPos[i] = -1;
        eHead[i] = -1;
        mark[i] = 0;
    }

    private static int hash(long k, int mask) {
        return (int) ((k * 0x9E3779B97F4A7C15L) >>> 36) & mask;
    }

    public int find(long p) {
        int h = hash(p, hmask);
        while (true) {
            int v = hvals[h];
            if (v < 0) return NIL;
            if (hkeys[h] == p) return v;
            h = (h + 1) & hmask;
        }
    }

    public int findOrCreate(long p) {
        int slot = hash(p, hmask);
        while (true) {
            int v = hvals[slot];
            if (v < 0) break;
            if (hkeys[slot] == p) return v;
            slot = (slot + 1) & hmask;
        }
        if (size == pos.length) growNodes();
        int i = size++;
        pos[i] = p;
        g[i] = Double.POSITIVE_INFINITY;
        f[i] = Double.POSITIVE_INFINITY;
        h[i] = 0;
        parent[i] = NIL;
        dirIn[i] = -1;
        state[i] = 0;
        heapPos[i] = -1;
        eHead[i] = -1;
        mark[i] = 0;
        hkeys[slot] = p;
        hvals[slot] = i;
        if (size * 2 > hkeys.length) rehash();
        return i;
    }

    private void growNodes() {
        int n = pos.length * 2;
        pos = Arrays.copyOf(pos, n);
        g = Arrays.copyOf(g, n);
        f = Arrays.copyOf(f, n);
        h = Arrays.copyOf(h, n);
        parent = Arrays.copyOf(parent, n);
        dirIn = Arrays.copyOf(dirIn, n);
        state = Arrays.copyOf(state, n);
        heapPos = Arrays.copyOf(heapPos, n);
        eHead = Arrays.copyOf(eHead, n);
        mark = Arrays.copyOf(mark, n);
        heap = Arrays.copyOf(heap, n);
    }

    private void rehash() {
        int n = hkeys.length * 2;
        hkeys = new long[n];
        hvals = new int[n];
        Arrays.fill(hvals, -1);
        hmask = n - 1;
        for (int i = 0; i < size; i++) {
            int h = hash(pos[i], hmask);
            while (hvals[h] >= 0) h = (h + 1) & hmask;
            hkeys[h] = pos[i];
            hvals[h] = i;
        }
    }

    private boolean less(int a, int b) {
        double fa = f[a], fb = f[b];
        return fa < fb || (fa == fb && g[a] > g[b]);
    }

    public boolean heapEmpty() {
        return heapSize == 0;
    }

    public void heapPush(int n) {
        int i = heapSize++;
        heap[i] = n;
        heapPos[n] = i;
        siftUp(i);
    }

    public void heapDecrease(int n) {
        siftUp(heapPos[n]);
    }

    public int heapPop() {
        int top = heap[0];
        heapPos[top] = -1;
        int last = heap[--heapSize];
        if (heapSize > 0) {
            heap[0] = last;
            heapPos[last] = 0;
            siftDown(0);
        }
        return top;
    }

    public int heapPeek() {
        return heap[0];
    }

    private void siftUp(int i) {
        final int[] heap = this.heap;
        final int[] heapPos = this.heapPos;
        final double[] f = this.f;
        final double[] g = this.g;
        final int n = heap[i];
        final double fn = f[n];
        final double gn = g[n];
        while (i > 0) {
            int p = (i - 1) >>> 1;
            int pn = heap[p];
            double fp = f[pn];
            if (!(fn < fp || (fn == fp && gn > g[pn]))) break;
            heap[i] = pn;
            heapPos[pn] = i;
            i = p;
        }
        heap[i] = n;
        heapPos[n] = i;
    }

    private void siftDown(int i) {
        final int[] heap = this.heap;
        final int[] heapPos = this.heapPos;
        final double[] f = this.f;
        final double[] g = this.g;
        final int size = this.heapSize;
        final int n = heap[i];
        final double fn = f[n];
        final double gn = g[n];
        final int half = size >>> 1;
        while (i < half) {
            int c = (i << 1) + 1;
            int cn = heap[c];
            double fc = f[cn];
            double gc = g[cn];
            int r = c + 1;
            if (r < size) {
                int rn = heap[r];
                double fr = f[rn];
                double gr = g[rn];
                if (fr < fc || (fr == fc && gr > gc)) {
                    c = r;
                    cn = rn;
                    fc = fr;
                    gc = gr;
                }
            }
            if (!(fc < fn || (fc == fn && gc > gn))) break;
            heap[i] = cn;
            heapPos[cn] = i;
            i = c;
        }
        heap[i] = n;
        heapPos[n] = i;
    }

    public void heapify() {
        for (int i = (heapSize >>> 1) - 1; i >= 0; i--) siftDown(i);
        for (int i = 0; i < heapSize; i++) heapPos[heap[i]] = i;
    }

    public int heapAt(int i) {
        return heap[i];
    }

    public void heapClear() {
        for (int i = 0; i < heapSize; i++) heapPos[heap[i]] = -1;
        heapSize = 0;
    }
}
