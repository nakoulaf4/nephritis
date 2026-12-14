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

        SnapshotTerrain(Terrain src, byte[] data, int used, byte[] srcFloors) {
            this.minY = src.minY();
            this.maxY = src.maxY();
            this.malus = new double[256];
            this.flags = new int[256];
            this.needsHeadroom = new boolean[256];
            this.floors = srcFloors != null ? Arrays.copyOf(srcFloors, srcFloors.length) : null;
            boolean[] seen = new boolean[256];
            for (int i = 0; i < used; i++) {
                int v = data[i] & 0xFF;
                if (v >= 3) {
                    int cls = v - 3;
                    if (!seen[cls]) {
                        seen[cls] = true;
                        malus[cls] = src.malus(cls);
                        flags[cls] = src.flags(cls);
                        needsHeadroom[cls] = src.needsHeadroom(cls);
                    }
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

    byte[] data = new byte[BLOCK * 64];
    short[] nb = new short[BLOCK * 64];

    private int lastBx = Integer.MIN_VALUE, lastBy, lastBz;
    private int lastOff = -1;

    public long terrainCalls;

    public int stepUp = 1;

    final byte[] floors;

    int jump16 = 18;

    int jumpSlack = 2;

    int blockedSlack = Terrain.FLOOR_HIGH - 18;

    private byte[] jc;

    private byte[] jcOther;
    private byte[] jcOtherFloor;

    private byte[] bf;

    public CellCache(Terrain terrain) {
        this.terrain = terrain;
        this.minY = terrain.minY();
        this.maxY = terrain.maxY();
        this.floors = terrain.floors();
        this.readOnly = false;
        Arrays.fill(offs, -1);
    }

    private CellCache(CellCache src) {
        int used = src.blocks * BLOCK;
        this.terrain = new SnapshotTerrain(src.terrain, src.data, used, src.floors);
        this.minY = src.minY;
        this.maxY = src.maxY;
        this.floors = this.terrain.floors();
        this.readOnly = true;
        this.keys = Arrays.copyOf(src.keys, src.keys.length);
        this.offs = Arrays.copyOf(src.offs, src.offs.length);
        this.mask = src.mask;
        this.blocks = src.blocks;
        this.data = Arrays.copyOf(src.data, used);
        this.nb = new short[0];
        this.stepUp = src.stepUp;
        this.jump16 = src.jump16;
        this.jumpSlack = src.jumpSlack;
        this.blockedSlack = src.blockedSlack;
        this.jc = src.jc != null ? Arrays.copyOf(src.jc, Math.min(used, src.jc.length)) : null;
        this.jcOther = src.jcOther != null ? Arrays.copyOf(src.jcOther, Math.min(used, src.jcOther.length)) : null;
        this.jcOtherFloor = src.jcOtherFloor != null ? Arrays.copyOf(src.jcOtherFloor, Math.min(used, src.jcOtherFloor.length)) : null;
        this.bf = src.bf != null ? Arrays.copyOf(src.bf, Math.min(used, src.bf.length)) : null;
    }

    public CellCache snapshot() {
        return new CellCache(this);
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

    boolean headroom(int x, int y, int z, int floor16) {

        if (floor16 > 0 || floor16 < Byte.MIN_VALUE) return terrain.jumpClear(x, y, z, floor16);
        int i = blockOffset(x, y, z) + local(x, y, z);
        int shift = floor16 == 0 ? 0 : floor16 == -8 ? 2 : floor16 == -1 ? 4 : floor16 == -2 ? 6 : -1;
        if (shift >= 0) {
            byte[] m = jc;
            if (m == null || i >= m.length) {
                if (readOnly) throw SnapshotMiss.INSTANCE;
                jc = m = Arrays.copyOf(m == null ? new byte[0] : m, data.length);
            }
            int packed = m[i] & 0xFF;
            int v = (packed >>> shift) & 3;
            if (v == 0) {
                if (readOnly) throw SnapshotMiss.INSTANCE;
                v = terrain.jumpClear(x, y, z, floor16) ? 1 : 2;
                m[i] = (byte) (packed | (v << shift));
            }
            return v == 1;
        }
        byte[] m = jcOther;
        byte[] f = jcOtherFloor;
        if (m == null || i >= m.length) {
            if (readOnly) throw SnapshotMiss.INSTANCE;
            jcOther = m = Arrays.copyOf(m == null ? new byte[0] : m, data.length);
            jcOtherFloor = f = Arrays.copyOf(f == null ? new byte[0] : f, data.length);
        }
        int v = m[i];
        if (v == 0 || f[i] != floor16) {
            if (readOnly) throw SnapshotMiss.INSTANCE;
            v = terrain.jumpClear(x, y, z, floor16) ? 1 : 2;
            m[i] = (byte) v;
            f[i] = (byte) floor16;
        }
        return v == 1;
    }

    int blockedFloor16(int x, int y, int z) {
        if (y < minY || y > maxY) return terrain.blockedFloor16(x, y, z);
        int i = blockOffset(x, y, z) + local(x, y, z);
        byte[] m = bf;
        if (m == null || i >= m.length) {
            if (readOnly) throw SnapshotMiss.INSTANCE;
            bf = m = Arrays.copyOf(m == null ? new byte[0] : m, data.length);
        }
        int v = m[i] & 0xFF;
        if (v != 0) return v - 128;
        if (readOnly) throw SnapshotMiss.INSTANCE;
        int raw = terrain.blockedFloor16(x, y, z);
        if (raw >= -127 && raw <= 127) m[i] = (byte) (raw + 128);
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
        int used = blocks * BLOCK;
        Arrays.fill(data, 0, used, (byte) 0);
        Arrays.fill(nb, 0, used, (short) 0);
        if (jc != null) Arrays.fill(jc, 0, Math.min(used, jc.length), (byte) 0);
        if (jcOther != null) Arrays.fill(jcOther, 0, Math.min(used, jcOther.length), (byte) 0);
        if (jcOtherFloor != null) Arrays.fill(jcOtherFloor, 0, Math.min(used, jcOtherFloor.length), (byte) 0);
        if (bf != null) Arrays.fill(bf, 0, Math.min(used, bf.length), (byte) 0);
        Arrays.fill(offs, -1);
        blocks = 0;
        lastBx = Integer.MIN_VALUE;
        lastOff = -1;
        terrainCalls = 0;
    }

    int peekBlock(int x, int y, int z) {
        int bx = x >> 3, by = y >> 3, bz = z >> 3;
        if (bx == lastBx && by == lastBy && bz == lastBz) return lastOff;
        long key = Pos.pack(bx, by + 256, bz);
        int h = (int) ((key * 0x9E3779B97F4A7C15L) >>> 40) & mask;
        while (true) {
            int o = offs[h];
            if (o < 0) return -1;
            if (keys[h] == key) return o;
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
                    int o = peekBlock(bx << 3, by << 3, bz << 3);
                    if (o < 0) continue;
                    any = true;
                    Arrays.fill(data, o, o + BLOCK, (byte) 0);
                    Arrays.fill(nb, o, o + BLOCK, (short) 0);
                    if (jc != null && o < jc.length) Arrays.fill(jc, o, Math.min(o + BLOCK, jc.length), (byte) 0);
                    if (jcOther != null && o < jcOther.length) Arrays.fill(jcOther, o, Math.min(o + BLOCK, jcOther.length), (byte) 0);
                    if (jcOtherFloor != null && o < jcOtherFloor.length) Arrays.fill(jcOtherFloor, o, Math.min(o + BLOCK, jcOtherFloor.length), (byte) 0);
                    if (bf != null && o < bf.length) Arrays.fill(bf, o, Math.min(o + BLOCK, bf.length), (byte) 0);
                }
            }
        }
        return any;
    }

    public void invalidate(int x, int y, int z, int r) {
        for (int cx = x - r; cx <= x + r; cx++) {
            for (int cy = y - r; cy <= y + r; cy++) {
                for (int cz = z - r; cz <= z + r; cz++) {
                    int o = peekBlock(cx, cy, cz);
                    if (o >= 0) {
                        int i = o + local(cx, cy, cz);
                        data[i] = 0;
                        nb[i] = 0;
                        if (jc != null && i < jc.length) jc[i] = 0;
                        if (jcOther != null && i < jcOther.length) jcOther[i] = 0;
                        if (jcOtherFloor != null && i < jcOtherFloor.length) jcOtherFloor[i] = 0;
                        if (bf != null && i < bf.length) bf[i] = 0;
                    }
                }
            }
        }
    }

    int blockOffset(int x, int y, int z) {
        int bx = x >> 3, by = y >> 3, bz = z >> 3;
        if (bx == lastBx && by == lastBy && bz == lastBz) return lastOff;
        long key = Pos.pack(bx, by + 256, bz);
        int h = (int) ((key * 0x9E3779B97F4A7C15L) >>> 40) & mask;
        while (true) {
            int o = offs[h];
            if (o < 0) break;
            if (keys[h] == key) {
                lastBx = bx;
                lastBy = by;
                lastBz = bz;
                lastOff = o;
                return o;
            }
            h = (h + 1) & mask;
        }
        if (readOnly) throw SnapshotMiss.INSTANCE;
        int o = blocks * BLOCK;
        if (o + BLOCK > data.length) {
            data = Arrays.copyOf(data, data.length * 2);
            nb = Arrays.copyOf(nb, nb.length * 2);
        }
        keys[h] = key;
        offs[h] = o;
        blocks++;
        if (blocks * 2 > offs.length) rehash();
        lastBx = bx;
        lastBy = by;
        lastBz = bz;
        lastOff = o;
        return o;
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

    int classify(int i, int x, int y, int z) {
        terrainCalls++;
        int c = terrain.cell(x, y, z);
        int v = c < 0 ? 1 : c == 0 ? 2 : 2 + c;
        data[i] = (byte) v;
        return v;
    }

    public int cell(int x, int y, int z) {
        if (y < minY || y > maxY) return Terrain.BLOCKED;
        int i = blockOffset(x, y, z) + local(x, y, z);
        int v = data[i] & 0xFF;
        if (v == 0) v = classify(i, x, y, z);
        return v == 1 ? Terrain.BLOCKED : v - 2;
    }
}
