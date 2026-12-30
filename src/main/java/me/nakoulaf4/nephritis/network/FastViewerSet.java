package me.nakoulaf4.nephritis.network;

import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerPlayerConnection;

import java.util.AbstractSet;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * Identity-semantics Set<ServerPlayerConnection> with inline single-viewer and dense array storage.
 * Eliminates Collections$SetFromMap -> IdentityHashMap pointer chases on hot broadcast/isEmpty paths
 * while staying 100% synchronized if external mods mutate ChunkMap$TrackedEntity.seenBy directly.
 */
public final class FastViewerSet extends AbstractSet<ServerPlayerConnection> {
    private static final int MAP_THRESHOLD = 32;

    private ServerPlayerConnection sole;
    private ServerPlayerConnection[] arr;
    private IdentityHashMap<ServerPlayerConnection, Integer> indexMap;
    private int count;

    public int viewerCount() {
        return this.count;
    }

    public boolean hasNoViewers() {
        return this.count == 0;
    }

    public void broadcast(Packet<?> packet) {
        int n = this.count;
        if (n == 0) return;
        if (n == 1) {
            this.sole.send(packet);
            return;
        }
        ServerPlayerConnection[] a = this.arr;
        for (int i = 0; i < n; i++) {
            a[i].send(packet);
        }
    }

    @Override
    public int size() {
        return this.count;
    }

    @Override
    public boolean isEmpty() {
        return this.count == 0;
    }

    @Override
    public boolean contains(Object o) {
        int n = this.count;
        if (n == 0 || o == null) return false;
        if (n == 1) return this.sole == o;
        IdentityHashMap<ServerPlayerConnection, Integer> map = this.indexMap;
        if (map != null) return map.containsKey(o);
        ServerPlayerConnection[] a = this.arr;
        for (int i = 0; i < n; i++) {
            if (a[i] == o) return true;
        }
        return false;
    }

    @Override
    public boolean add(ServerPlayerConnection conn) {
        if (conn == null) return false;
        int n = this.count;
        if (n == 0) {
            this.sole = conn;
            this.count = 1;
            return true;
        }
        if (n == 1) {
            if (this.sole == conn) return false;
            ServerPlayerConnection[] a = new ServerPlayerConnection[4];
            a[0] = this.sole;
            a[1] = conn;
            this.sole = null;
            this.arr = a;
            this.count = 2;
            return true;
        }
        IdentityHashMap<ServerPlayerConnection, Integer> map = this.indexMap;
        if (map != null) {
            if (map.containsKey(conn)) return false;
        } else {
            ServerPlayerConnection[] a = this.arr;
            for (int i = 0; i < n; i++) {
                if (a[i] == conn) return false;
            }
        }
        ServerPlayerConnection[] a = this.arr;
        if (n == a.length) {
            a = Arrays.copyOf(a, n << 1);
            this.arr = a;
        }
        a[n] = conn;
        this.count = n + 1;
        if (map != null) {
            map.put(conn, n);
        } else if (this.count > MAP_THRESHOLD) {
            IdentityHashMap<ServerPlayerConnection, Integer> created = new IdentityHashMap<>(this.count * 2);
            for (int i = 0; i < this.count; i++) {
                created.put(a[i], i);
            }
            this.indexMap = created;
        }
        return true;
    }

    @Override
    public boolean remove(Object o) {
        int n = this.count;
        if (n == 0 || o == null) return false;
        if (n == 1) {
            if (this.sole == o) {
                this.sole = null;
                this.count = 0;
                return true;
            }
            return false;
        }
        int idx = -1;
        IdentityHashMap<ServerPlayerConnection, Integer> map = this.indexMap;
        if (map != null) {
            Integer boxed = map.remove(o);
            if (boxed == null) return false;
            idx = boxed;
        } else {
            ServerPlayerConnection[] a = this.arr;
            for (int i = 0; i < n; i++) {
                if (a[i] == o) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) return false;
        }
        removeAt(idx, map);
        return true;
    }

    private void removeAt(int idx, IdentityHashMap<ServerPlayerConnection, Integer> map) {
        ServerPlayerConnection[] a = this.arr;
        int last = --this.count;
        if (idx != last) {
            ServerPlayerConnection moved = a[last];
            a[idx] = moved;
            if (map != null) {
                map.put(moved, idx);
            }
        }
        a[last] = null;
        if (last == 1) {
            this.sole = a[0];
            this.arr = null;
            this.indexMap = null;
        } else if (last == 0) {
            this.sole = null;
            this.arr = null;
            this.indexMap = null;
        } else if (map != null && last <= MAP_THRESHOLD / 2) {
            this.indexMap = null;
        }
    }

    @Override
    public void clear() {
        int n = this.count;
        if (n == 0) return;
        this.sole = null;
        if (this.arr != null) {
            Arrays.fill(this.arr, 0, n, null);
            this.arr = null;
        }
        this.indexMap = null;
        this.count = 0;
    }

    @Override
    public Iterator<ServerPlayerConnection> iterator() {
        return new ViewerIterator();
    }

    private final class ViewerIterator implements Iterator<ServerPlayerConnection> {
        private int cursor;
        private int lastRet = -1;

        @Override
        public boolean hasNext() {
            return cursor < count;
        }

        @Override
        public ServerPlayerConnection next() {
            int n = count;
            int i = cursor;
            if (i >= n) throw new NoSuchElementException();
            cursor = i + 1;
            lastRet = i;
            return n == 1 ? sole : arr[i];
        }

        @Override
        public void remove() {
            int idx = lastRet;
            if (idx < 0) throw new IllegalStateException();
            lastRet = -1;
            if (count == 1) {
                sole = null;
                count = 0;
                cursor = 0;
                return;
            }
            ServerPlayerConnection target = arr[idx];
            IdentityHashMap<ServerPlayerConnection, Integer> map = indexMap;
            if (map != null) map.remove(target);
            removeAt(idx, map);
            cursor = idx;
        }
    }
}
