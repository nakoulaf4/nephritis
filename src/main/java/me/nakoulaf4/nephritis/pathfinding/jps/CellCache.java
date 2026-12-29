package me.nakoulaf4.nephritis.pathfinding.jps;

import java.util.Arrays;

public final class CellCache {
    static final int BLOCK = 512;

    public static final class SnapshotMiss extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public static final SnapshotMiss INSTANCE = new SnapshotMiss();

        private SnapshotMiss() {
            super(null, null, false, false);
        }
    }

    private static final class SnapshotTerrain implements Terrain {
        private final int minY, maxY;
        private final double[] malus;
        private final int[] flags;
        private final boolean[] needsHeadroom;
        private final byte[] floors;

        SnapshotTerrain(Terrain src, long[] seenClasses, byte[] srcFloors) {
            this.minY = src.minY();
            this.maxY = src.maxY();
            this.malus = new double[256];
            this.flags = new int[256];
            this.needsHeadroom = new boolean[256];
            this.floors = srcFloors != null ? Arrays.copyOf(srcFloors, srcFloors.length) : null;
            for (int w = 0; w < 4; w++) {
                long bits = seenClasses[w];
                while (bits != 0L) {
                    int b = Long.numberOfTrailingZeros(bits);
                    int cls = (w << 6) | b;
                    malus[cls] = src.malus(cls);
                    flags[cls] = src.flags(cls);
                    needsHeadroom[cls] = src.needsHeadroom(cls);
                    bits &= bits - 1L;
                }
            }
        }

        @Override
        public int cell(int x, int y, int z) {
            throw SnapshotMiss.INSTANCE;
        }

        @Override
        public double malus(int cls) {
            return malus[cls];
        }

        @Override
        public int flags(int cls) {
            return flags[cls];
        }

        @Override
        public byte[] floors() {
            return floors;
        }

        @Override
        public int blockedFloor16(int x, int y, int z) {
            throw SnapshotMiss.INSTANCE;
        }

        @Override
        public boolean needsHeadroom(int cls) {
            return needsHeadroom[cls];
        }

        @Override
        public boolean jumpClear(int x, int y, int z, int floor16) {
            throw SnapshotMiss.INSTANCE;
        }

        @Override
        public int minY() {
            return minY;
        }

        @Override
        public int maxY() {
            return maxY;
        }
    }

    private final Terrain terrain;
    private final int minY, maxY;
    private final boolean readOnly;

    private long[] keys = new long[256];
    private int[] offs = new int[256];
    private int mask = 255;
    private int blocks;

    byte[][] dataBlocks = new byte[64][];
    short[][] nbBlocks = new short[64][];
    private int[] dataWriteGen = new int[64];

    private int lastBx = Integer.MIN_VALUE, lastBy, lastBz;
    private int lastBlock = -1;
    private byte[] lastData;

    public long terrainCalls;
    public int stepUp = 1;
    final byte[] floors;
    int jump16 = 18;
    int jumpSlack = 2;
    int blockedSlack = Terrain.FLOOR_HIGH - 18;

    private byte[][] jcBlocks;
    private int[] jcWriteGen;

    private byte[][] jcOtherBlocks;
    private byte[][] jcOtherFloorBlocks;
    private int[] jcOtherWriteGen;

    private byte[][] bfBlocks;
    private int[] bfWriteGen;

    private final long[] seenClasses = new long[4];
    private int version;
    private int snapGen;

    public CellCache(Terrain terrain) {
        this.terrain = terrain;
        this.minY = terrain.minY();
        this.maxY = terrain.maxY();
        this.floors = terrain.floors();
        this.readOnly = false;
        Arrays.fill(offs, -1);
    }

    private CellCache(CellCache src) {
        src.advanceSnapGen();
        int nBlocks = src.blocks;
        this.terrain = new SnapshotTerrain(src.terrain, src.seenClasses, src.floors);
        this.minY = src.minY;
        this.maxY = src.maxY;
        this.floors = this.terrain.floors();
        this.readOnly = true;
        this.keys = Arrays.copyOf(src.keys, src.keys.length);
        this.offs = Arrays.copyOf(src.offs, src.offs.length);
        this.mask = src.mask;
        this.blocks = nBlocks;
        this.dataBlocks = Arrays.copyOf(src.dataBlocks, nBlocks);
        this.nbBlocks = null;
        this.dataWriteGen = null;
        this.stepUp = src.stepUp;
        this.jump16 = src.jump16;
        this.jumpSlack = src.jumpSlack;
        this.blockedSlack = src.blockedSlack;
        this.jcBlocks = src.jcBlocks != null ? Arrays.copyOf(src.jcBlocks, Math.min(nBlocks, src.jcBlocks.length)) : null;
        this.jcOtherBlocks = src.jcOtherBlocks != null ? Arrays.copyOf(src.jcOtherBlocks, Math.min(nBlocks, src.jcOtherBlocks.length)) : null;
        this.jcOtherFloorBlocks = src.jcOtherFloorBlocks != null ? Arrays.copyOf(src.jcOtherFloorBlocks, Math.min(nBlocks, src.jcOtherFloorBlocks.length)) : null;
        this.bfBlocks = src.bfBlocks != null ? Arrays.copyOf(src.bfBlocks, Math.min(nBlocks, src.bfBlocks.length)) : null;
    }

    private CellCache(CellCache immutable, boolean shallow) {
        this.terrain = immutable.terrain;
        this.minY = immutable.minY;
        this.maxY = immutable.maxY;
        this.floors = immutable.floors;
        this.readOnly = true;
        this.keys = immutable.keys;
        this.offs = immutable.offs;
        this.mask = immutable.mask;
        this.blocks = immutable.blocks;
        this.dataBlocks = immutable.dataBlocks;
        this.nbBlocks = null;
        this.dataWriteGen = null;
        this.stepUp = immutable.stepUp;
        this.jump16 = immutable.jump16;
        this.jumpSlack = immutable.jumpSlack;
        this.blockedSlack = immutable.blockedSlack;
        this.jcBlocks = immutable.jcBlocks;
        this.jcOtherBlocks = immutable.jcOtherBlocks;
        this.jcOtherFloorBlocks = immutable.jcOtherFloorBlocks;
        this.bfBlocks = immutable.bfBlocks;
    }

    private void advanceSnapGen() {
        if (snapGen == Integer.MAX_VALUE) {
            snapGen = 1;
            Arrays.fill(dataWriteGen, 0, blocks, 0);
            if (jcWriteGen != null) Arrays.fill(jcWriteGen, 0, Math.min(blocks, jcWriteGen.length), 0);
            if (jcOtherWriteGen != null) Arrays.fill(jcOtherWriteGen, 0, Math.min(blocks, jcOtherWriteGen.length), 0);
            if (bfWriteGen != null) Arrays.fill(bfWriteGen, 0, Math.min(blocks, bfWriteGen.length), 0);
        } else {
            snapGen++;
        }
    }

    public CellCache shallowView() {
        return new CellCache(this, true);
    }

    public CellCache snapshot() {
        return new CellCache(this);
    }

    public CellCache snapshot(int gx, int gy, int gz, int radius) {
        return new CellCache(this);
    }

    public int version() {
        return version;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public void configure(Config cfg) {
        stepUp = cfg.maxStepUp;
        jump16 = Math.max(cfg.jump16, 16 * cfg.maxStepUp);
        jumpSlack = jump16 - 16;
        blockedSlack = Terrain.FLOOR_HIGH - jump16;
    }

    private byte[] cowDataBlock(int b) {
        byte[] blk = dataBlocks[b];
        if (dataWriteGen[b] < snapGen) {
            blk = Arrays.copyOf(blk, BLOCK);
            dataBlocks[b] = blk;
            dataWriteGen[b] = snapGen;
            if (lastBlock == b) lastData = blk;
        }
        return blk;
    }

    private byte[] ensureJcBlock(int b) {
        if (jcBlocks == null) {
            int cap = Math.max(dataBlocks.length, b + 1);
            jcBlocks = new byte[cap][];
            jcWriteGen = new int[cap];
        } else if (b >= jcBlocks.length) {
            int cap = Math.max(dataBlocks.length, b + 1);
            jcBlocks = Arrays.copyOf(jcBlocks, cap);
            jcWriteGen = Arrays.copyOf(jcWriteGen, cap);
        }
        byte[] blk = jcBlocks[b];
        if (blk == null) {
            blk = new byte[BLOCK];
            jcBlocks[b] = blk;
            jcWriteGen[b] = snapGen;
        } else if (jcWriteGen[b] < snapGen) {
            blk = Arrays.copyOf(blk, BLOCK);
            jcBlocks[b] = blk;
            jcWriteGen[b] = snapGen;
        }
        return blk;
    }

    private void ensureJcOtherBlocks(int b) {
        if (jcOtherBlocks == null) {
            int cap = Math.max(dataBlocks.length, b + 1);
            jcOtherBlocks = new byte[cap][];
            jcOtherFloorBlocks = new byte[cap][];
            jcOtherWriteGen = new int[cap];
        } else if (b >= jcOtherBlocks.length) {
            int cap = Math.max(dataBlocks.length, b + 1);
            jcOtherBlocks = Arrays.copyOf(jcOtherBlocks, cap);
            jcOtherFloorBlocks = Arrays.copyOf(jcOtherFloorBlocks, cap);
            jcOtherWriteGen = Arrays.copyOf(jcOtherWriteGen, cap);
        }
        byte[] mb = jcOtherBlocks[b];
        if (mb == null) {
            jcOtherBlocks[b] = new byte[BLOCK];
            jcOtherFloorBlocks[b] = new byte[BLOCK];
            jcOtherWriteGen[b] = snapGen;
        } else if (jcOtherWriteGen[b] < snapGen) {
            jcOtherBlocks[b] = Arrays.copyOf(mb, BLOCK);
            jcOtherFloorBlocks[b] = Arrays.copyOf(jcOtherFloorBlocks[b], BLOCK);
            jcOtherWriteGen[b] = snapGen;
        }
    }

    private byte[] ensureBfBlock(int b) {
        if (bfBlocks == null) {
            int cap = Math.max(dataBlocks.length, b + 1);
            bfBlocks = new byte[cap][];
            bfWriteGen = new int[cap];
        } else if (b >= bfBlocks.length) {
            int cap = Math.max(dataBlocks.length, b + 1);
            bfBlocks = Arrays.copyOf(bfBlocks, cap);
            bfWriteGen = Arrays.copyOf(bfWriteGen, cap);
        }
        byte[] blk = bfBlocks[b];
        if (blk == null) {
            blk = new byte[BLOCK];
            bfBlocks[b] = blk;
            bfWriteGen[b] = snapGen;
        } else if (bfWriteGen[b] < snapGen) {
            blk = Arrays.copyOf(blk, BLOCK);
            bfBlocks[b] = blk;
            bfWriteGen[b] = snapGen;
        }
        return blk;
    }

    boolean headroom(int x, int y, int z, int floor16) {
        if (floor16 > 0 || floor16 < Byte.MIN_VALUE) return terrain.jumpClear(x, y, z, floor16);
        int b = blockIndex(x, y, z);
        int li = local(x, y, z);
        int shift = floor16 == 0 ? 0 : floor16 == -8 ? 2 : floor16 == -1 ? 4 : floor16 == -2 ? 6 : -1;
        if (shift >= 0) {
            byte[] m = (jcBlocks != null && b < jcBlocks.length) ? jcBlocks[b] : null;
            int packed = m != null ? (m[li] & 0xFF) : 0;
            int v = (packed >>> shift) & 3;
            if (v == 0) {
                if (readOnly) throw SnapshotMiss.INSTANCE;
                v = terrain.jumpClear(x, y, z, floor16) ? 1 : 2;
                byte[] wm = ensureJcBlock(b);
                wm[li] = (byte) (packed | (v << shift));
                version++;
            }
            return v == 1;
        }
        byte[] m = (jcOtherBlocks != null && b < jcOtherBlocks.length) ? jcOtherBlocks[b] : null;
        byte[] f = m != null ? jcOtherFloorBlocks[b] : null;
        int v = m != null ? m[li] : 0;
        if (v == 0 || f[li] != floor16) {
            if (readOnly) throw SnapshotMiss.INSTANCE;
            v = terrain.jumpClear(x, y, z, floor16) ? 1 : 2;
            ensureJcOtherBlocks(b);
            jcOtherBlocks[b][li] = (byte) v;
            jcOtherFloorBlocks[b][li] = (byte) floor16;
            version++;
        }
        return v == 1;
    }

    int blockedFloor16(int x, int y, int z) {
        if (y < minY || y > maxY) return terrain.blockedFloor16(x, y, z);
        int b = blockIndex(x, y, z);
        int li = local(x, y, z);
        byte[] m = (bfBlocks != null && b < bfBlocks.length) ? bfBlocks[b] : null;
        int v = m != null ? (m[li] & 0xFF) : 0;
        if (v != 0) return v - 128;
        if (readOnly) throw SnapshotMiss.INSTANCE;
        int raw = terrain.blockedFloor16(x, y, z);
        if (raw >= -127 && raw <= 127) {
            byte[] wm = ensureBfBlock(b);
            wm[li] = (byte) (raw + 128);
            version++;
        }
        return raw;
    }

    int minY() {
        return minY;
    }

    int maxY() {
        return maxY;
    }

    public Terrain terrain() {
        return terrain;
    }

    public void clear() {
        dataBlocks = new byte[64][];
        nbBlocks = new short[64][];
        dataWriteGen = new int[64];
        jcBlocks = null;
        jcWriteGen = null;
        jcOtherBlocks = null;
        jcOtherFloorBlocks = null;
        jcOtherWriteGen = null;
        bfBlocks = null;
        bfWriteGen = null;
        Arrays.fill(offs, -1);
        Arrays.fill(seenClasses, 0L);
        blocks = 0;
        snapGen = 0;
        lastBx = Integer.MIN_VALUE;
        lastBlock = -1;
        lastData = null;
        terrainCalls = 0;
        version++;
    }

    int peekBlock(int x, int y, int z) {
        int bx = x >> 3, by = y >> 3, bz = z >> 3;
        if (bx == lastBx && by == lastBy && bz == lastBz) return lastBlock;
        long key = Pos.pack(bx, by + 256, bz);
        int h = (int) ((key * 0x9E3779B97F4A7C15L) >>> 40) & mask;
        while (true) {
            int b = offs[h];
            if (b < 0) return -1;
            if (keys[h] == key) return b;
            h = (h + 1) & mask;
        }
    }

    public boolean touches(int x, int y, int z, int r) {
        for (int bx = (x - r) >> 3; bx <= (x + r) >> 3; bx++) {
            for (int by = (y - r) >> 3; by <= (y + r) >> 3; by++) {
                for (int bz = (z - r) >> 3; bz <= (z + r) >> 3; bz++) {
                    if (peekBlock(bx << 3, by << 3, bz << 3) >= 0) return true;
                }
            }
        }
        return false;
    }

    public boolean touchesChunk(int minX, int minZ, int r) {
        for (int i = 0; i < offs.length; i++) {
            if (offs[i] < 0) continue;
            int bx = Pos.x(keys[i]) << 3, bz = Pos.z(keys[i]) << 3;
            if (bx + 7 >= minX - r && bx <= minX + 15 + r && bz + 7 >= minZ - r && bz <= minZ + 15 + r) return true;
        }
        return false;
    }

    public int blockCount() {
        return blocks;
    }

    public boolean invalidateChunk(int minX, int minZ, int r) {
        boolean any = false;
        for (int bx = (minX - r) >> 3; bx <= (minX + 15 + r) >> 3; bx++) {
            for (int bz = (minZ - r) >> 3; bz <= (minZ + 15 + r) >> 3; bz++) {
                for (int by = minY >> 3; by <= maxY >> 3; by++) {
                    int b = peekBlock(bx << 3, by << 3, bz << 3);
                    if (b < 0) continue;
                    any = true;
                    if (dataWriteGen[b] < snapGen) {
                        byte[] fresh = new byte[BLOCK];
                        dataBlocks[b] = fresh;
                        dataWriteGen[b] = snapGen;
                        if (lastBlock == b) lastData = fresh;
                    } else {
                        Arrays.fill(dataBlocks[b], (byte) 0);
                    }
                    Arrays.fill(nbBlocks[b], (short) 0);
                    if (jcBlocks != null && b < jcBlocks.length) jcBlocks[b] = null;
                    if (jcOtherBlocks != null && b < jcOtherBlocks.length) {
                        jcOtherBlocks[b] = null;
                        jcOtherFloorBlocks[b] = null;
                    }
                    if (bfBlocks != null && b < bfBlocks.length) bfBlocks[b] = null;
                }
            }
        }
        if (any) version++;
        return any;
    }

    public void invalidate(int x, int y, int z, int r) {
        boolean any = false;
        for (int cx = x - r; cx <= x + r; cx++) {
            for (int cy = y - r; cy <= y + r; cy++) {
                for (int cz = z - r; cz <= z + r; cz++) {
                    int b = peekBlock(cx, cy, cz);
                    if (b >= 0) {
                        any = true;
                        int li = local(cx, cy, cz);
                        cowDataBlock(b)[li] = 0;
                        nbBlocks[b][li] = 0;
                        if (jcBlocks != null && b < jcBlocks.length && jcBlocks[b] != null) {
                            ensureJcBlock(b)[li] = 0;
                        }
                        if (jcOtherBlocks != null && b < jcOtherBlocks.length && jcOtherBlocks[b] != null) {
                            ensureJcOtherBlocks(b);
                            jcOtherBlocks[b][li] = 0;
                            jcOtherFloorBlocks[b][li] = 0;
                        }
                        if (bfBlocks != null && b < bfBlocks.length && bfBlocks[b] != null) {
                            ensureBfBlock(b)[li] = 0;
                        }
                    }
                }
            }
        }
        if (any) version++;
    }

    int blockIndex(int x, int y, int z) {
        int bx = x >> 3, by = y >> 3, bz = z >> 3;
        if (bx == lastBx && by == lastBy && bz == lastBz) return lastBlock;
        return blockIndexSlow(bx, by, bz);
    }

    private int blockIndexSlow(int bx, int by, int bz) {
        long key = Pos.pack(bx, by + 256, bz);
        int h = (int) ((key * 0x9E3779B97F4A7C15L) >>> 40) & mask;
        while (true) {
            int b = offs[h];
            if (b < 0) break;
            if (keys[h] == key) {
                lastBx = bx;
                lastBy = by;
                lastBz = bz;
                lastBlock = b;
                lastData = dataBlocks[b];
                return b;
            }
            h = (h + 1) & mask;
        }
        if (readOnly) throw SnapshotMiss.INSTANCE;
        int b = blocks;
        if (b >= dataBlocks.length) {
            int newCap = dataBlocks.length * 2;
            dataBlocks = Arrays.copyOf(dataBlocks, newCap);
            nbBlocks = Arrays.copyOf(nbBlocks, newCap);
            dataWriteGen = Arrays.copyOf(dataWriteGen, newCap);
        }
        byte[] freshData = new byte[BLOCK];
        dataBlocks[b] = freshData;
        nbBlocks[b] = new short[BLOCK];
        dataWriteGen[b] = snapGen;
        keys[h] = key;
        offs[h] = b;
        blocks = b + 1;
        if (blocks * 2 > offs.length) rehash();
        lastBx = bx;
        lastBy = by;
        lastBz = bz;
        lastBlock = b;
        lastData = freshData;
        return b;
    }

    private void rehash() {
        long[] ok = keys;
        int[] oo = offs;
        int n = oo.length * 2;
        keys = new long[n];
        offs = new int[n];
        Arrays.fill(offs, -1);
        mask = n - 1;
        for (int i = 0; i < oo.length; i++) {
            if (oo[i] >= 0) {
                int h = (int) ((ok[i] * 0x9E3779B97F4A7C15L) >>> 40) & mask;
                while (offs[h] >= 0) h = (h + 1) & mask;
                keys[h] = ok[i];
                offs[h] = oo[i];
            }
        }
    }

    static int local(int x, int y, int z) {
        return ((y & 7) << 6) | ((z & 7) << 3) | (x & 7);
    }

    int classify(int b, int li, int x, int y, int z) {
        if (readOnly) throw SnapshotMiss.INSTANCE;
        terrainCalls++;
        int c = terrain.cell(x, y, z);
        int v = c < 0 ? 1 : c == 0 ? 2 : 2 + c;
        cowDataBlock(b)[li] = (byte) v;
        if (v >= 3) {
            int cls = v - 3;
            seenClasses[cls >>> 6] |= 1L << cls;
        }
        version++;
        return v;
    }

    public static final int UNCACHED = Integer.MIN_VALUE;

    public int cell(int x, int y, int z) {
        if (y < minY || y > maxY) return Terrain.BLOCKED;
        int bx = x >> 3, by = y >> 3, bz = z >> 3;
        int b;
        byte[] blk;
        if (bx == lastBx && by == lastBy && bz == lastBz) {
            b = lastBlock;
            blk = lastData;
        } else {
            b = blockIndexSlow(bx, by, bz);
            blk = dataBlocks[b];
        }
        int li = local(x, y, z);
        int v = blk[li] & 0xFF;
        if (v == 0) v = classify(b, li, x, y, z);
        return v == 1 ? Terrain.BLOCKED : v - 2;
    }

    public int cellIfCached(int x, int y, int z) {
        if (y < minY || y > maxY) return Terrain.BLOCKED;
        int bx = x >> 3, by = y >> 3, bz = z >> 3;
        byte[] blk;
        if (bx == lastBx && by == lastBy && bz == lastBz) {
            blk = lastData;
        } else {
            long key = Pos.pack(bx, by + 256, bz);
            int h = (int) ((key * 0x9E3779B97F4A7C15L) >>> 40) & mask;
            int b = -1;
            while (true) {
                int cand = offs[h];
                if (cand < 0) break;
                if (keys[h] == key) {
                    b = cand;
                    blk = dataBlocks[b];
                    lastBx = bx;
                    lastBy = by;
                    lastBz = bz;
                    lastBlock = b;
                    lastData = blk;
                    int v = blk[local(x, y, z)] & 0xFF;
                    if (v == 0) return UNCACHED;
                    return v == 1 ? Terrain.BLOCKED : v - 2;
                }
                h = (h + 1) & mask;
            }
            return UNCACHED;
        }
        int v = blk[local(x, y, z)] & 0xFF;
        if (v == 0) return UNCACHED;
        return v == 1 ? Terrain.BLOCKED : v - 2;
    }
}
