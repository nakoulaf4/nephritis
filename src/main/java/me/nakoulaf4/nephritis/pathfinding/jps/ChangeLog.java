package me.nakoulaf4.nephritis.pathfinding.jps;

public final class ChangeLog {

    public interface Sink {
        void block(int x, int y, int z);

        void chunk(int minX, int minZ);
    }

    public static final int CAP = 1 << 12;
    private static final int CHUNK_Y = 2047;

    private final long[] ring = new long[CAP];
    private long head;

    public synchronized void block(int x, int y, int z) {
        ring[(int) head & (CAP - 1)] = Pos.pack(x, y, z);
        head++;
    }

    public synchronized void chunk(int cx, int cz) {
        ring[(int) head & (CAP - 1)] = Pos.pack(cx << 4, CHUNK_Y, cz << 4);
        head++;
    }

    public synchronized long head() {
        return head;
    }

    public synchronized boolean replay(long since, Sink sink) {
        if (head - since > CAP) return false;
        for (long i = since; i < head; i++) {
            long p = ring[(int) i & (CAP - 1)];
            int y = Pos.y(p);
            if (y == CHUNK_Y) sink.chunk(Pos.x(p), Pos.z(p));
            else sink.block(Pos.x(p), y, Pos.z(p));
        }
        return true;
    }

    public synchronized boolean anyInBox(long since, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (head == since) return false;
        if (head - since > CAP) return true;
        for (long i = since; i < head; i++) {
            long p = ring[(int) i & (CAP - 1)];
            int x = Pos.x(p);
            int y = Pos.y(p);
            int z = Pos.z(p);
            if (y == CHUNK_Y) {
                if (x <= maxX && x + 15 >= minX && z <= maxZ && z + 15 >= minZ) return true;
            } else {
                if (x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ) return true;
            }
        }
        return false;
    }
}
