package me.nakoulaf4.nephritis.pathfinding.jps;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.function.Supplier;

public final class Handle implements ChangeLog.Sink {

    public static final class Policy {

        public int windowTicks = 100;

        public int idleTicks = 600;

        public int maxSessions = 32;

        public int stealTicks = 40;
    }

    private static final ArrayList<WeakReference<Handle>> LIVE = new ArrayList<>();

    private long lastTick = Long.MIN_VALUE / 2;
    private long lastUse;
    private MtSession session;
    private Terrain terrain;
    private int minY, maxY;
    private ChangeLog log;
    private long cursor;
    private long fingerprint;

    public boolean wantSession(long now, Policy p) {
        long dt = now - lastTick;
        lastTick = now;
        if (dt > p.idleTicks) drop();
        return dt <= p.windowTicks && (session != null || slotAvailable(now, p));
    }

    public MtSession open(int minY, int maxY, Supplier<? extends Terrain> factory, ChangeLog log, long fp, Policy p) {
        if (session != null && (minY != this.minY || maxY != this.maxY)) drop();
        if (session == null) {
            if (!register(this, p)) return null;
            terrain = factory.get();
            session = new MtSession(terrain);
            this.minY = minY;
            this.maxY = maxY;
            this.log = log;
            cursor = log.head();
            fingerprint = fp;
        } else if (this.log != log || fp != fingerprint) {
            session.reset();
            this.log = log;
            cursor = log.head();
            fingerprint = fp;
        } else {
            long head = log.head();
            if (head != cursor) {
                if (!log.replay(cursor, this)) session.reset();
                cursor = head;
            }
        }
        lastUse = lastTick;
        return session;
    }

    public Terrain terrain() {
        return terrain;
    }

    public boolean hasSession() {
        return session != null;
    }

    public void drop() {
        session = null;
        terrain = null;
        log = null;
    }

    @Override
    public void block(int x, int y, int z) {
        session.notifyChange(x, y, z);
    }

    @Override
    public void chunk(int minX, int minZ) {
        session.notifyChunk(minX, minZ);
    }

    private static void sweep() {
        for (int i = LIVE.size() - 1; i >= 0; i--) {
            Handle o = LIVE.get(i).get();
            if (o == null || o.session == null) LIVE.remove(i);
        }
    }

    private static int oldest() {
        int victim = -1;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < LIVE.size(); i++) {
            Handle o = LIVE.get(i).get();
            long u = o == null ? Long.MIN_VALUE : o.lastUse;
            if (u < oldest) {
                oldest = u;
                victim = i;
            }
        }
        return victim;
    }

    private static boolean idle(int index, long now, Policy p) {
        Handle o = LIVE.get(index).get();
        return o == null || now - o.lastUse >= p.stealTicks;
    }

    private static synchronized boolean slotAvailable(long now, Policy p) {
        sweep();
        if (LIVE.size() < Math.max(1, p.maxSessions)) return true;
        int victim = oldest();
        return victim >= 0 && idle(victim, now, p);
    }

    private static synchronized boolean register(Handle h, Policy p) {
        sweep();
        while (LIVE.size() >= Math.max(1, p.maxSessions)) {
            int victim = oldest();
            if (victim < 0 || !idle(victim, h.lastTick, p)) return false;
            Handle v = LIVE.remove(victim).get();
            if (v != null) v.drop();
        }
        LIVE.add(new WeakReference<>(h));
        return true;
    }

    public static synchronized int liveSessions() {
        int n = 0;
        for (WeakReference<Handle> w : LIVE) {
            Handle o = w.get();
            if (o != null && o.session != null) n++;
        }
        return n;
    }

    public static synchronized void dropAll() {
        for (WeakReference<Handle> w : LIVE) {
            Handle o = w.get();
            if (o != null) o.drop();
        }
        LIVE.clear();
    }
}
