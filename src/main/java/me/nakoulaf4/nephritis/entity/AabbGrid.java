package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

final class AabbGrid<E> {
    static final int CELL_SHIFT = 4;
    static final int MAX_QUERY_CELLS = 4096;
    static final int MAX_ENTITY_CELLS = 1024;

    static final int NATIVE_MIN_BOXES = 32;

    private static final int PLANES = 6;
    private static final int INITIAL_CAPACITY = 8;

    private final Long2ObjectOpenHashMap<Bucket> buckets = new Long2ObjectOpenHashMap<>();
    private final IdentityHashMap<E, Placement> placements = new IdentityHashMap<>();

    private final Set<E> oversized = Collections.newSetFromMap(new IdentityHashMap<>());

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final class Scratch {
        final double[] query = new double[8];
        int[] hits = new int[64];

        int[] hits(int needed) {
            if (hits.length < needed) hits = new int[Math.max(needed, hits.length * 2)];
            return hits;
        }
    }

    private static final class Placement {
        final int minCx, minCz, maxCx, maxCz;
        final int[] slots;

        Placement(int minCx, int minCz, int maxCx, int maxCz) {
            long width = (long) maxCx - minCx + 1L;
            long depth = (long) maxCz - minCz + 1L;
            long count = width * depth;
            if (width <= 0L || depth <= 0L || width > MAX_ENTITY_CELLS || depth > MAX_ENTITY_CELLS || count > MAX_ENTITY_CELLS) {
                throw new IllegalArgumentException("Invalid placement cell range");
            }
            this.minCx = minCx;
            this.minCz = minCz;
            this.maxCx = maxCx;
            this.maxCz = maxCz;
            this.slots = new int[(int) count];
        }

        int index(int cx, int cz) {
            return (cx - minCx) * (maxCz - minCz + 1) + (cz - minCz);
        }

        boolean sameRange(int minCx, int minCz, int maxCx, int maxCz) {
            return this.minCx == minCx && this.minCz == minCz && this.maxCx == maxCx && this.maxCz == maxCz;
        }
    }

    private static final class Bucket {
        final int cx, cz;

        double[] planes = new double[PLANES * INITIAL_CAPACITY];
        Object[] owners = new Object[INITIAL_CAPACITY];
        Placement[] places = new Placement[INITIAL_CAPACITY];
        int count;

        Bucket(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }

        int append(Object owner, Placement placement,
                   double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            int stride = planes.length / PLANES;
            if (count == stride) {
                int grown = stride * 2;
                double[] next = new double[PLANES * grown];
                for (int plane = 0; plane < PLANES; plane++) {
                    System.arraycopy(planes, plane * stride, next, plane * grown, count);
                }
                planes = next;
                owners = java.util.Arrays.copyOf(owners, grown);
                places = java.util.Arrays.copyOf(places, grown);
            }
            int slot = count++;
            owners[slot] = owner;
            places[slot] = placement;
            write(slot, minX, minY, minZ, maxX, maxY, maxZ);
            return slot;
        }

        void write(int slot, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            double[] p = planes;
            int stride = p.length / PLANES;
            p[slot] = minX;
            p[stride + slot] = minY;
            p[2 * stride + slot] = minZ;
            p[3 * stride + slot] = maxX;
            p[4 * stride + slot] = maxY;
            p[5 * stride + slot] = maxZ;
        }

        void removeAt(int slot) {
            int last = --count;
            if (slot != last) {
                double[] p = planes;
                int stride = p.length / PLANES;
                for (int plane = 0; plane < PLANES; plane++) {
                    p[plane * stride + slot] = p[plane * stride + last];
                }
                Placement moved = places[last];
                owners[slot] = owners[last];
                places[slot] = moved;
                moved.slots[moved.index(cx, cz)] = slot;
            }
            owners[last] = null;
            places[last] = null;
        }

        int filter(double[] query, Scratch scratch) {
            final double[] p = planes;
            final int stride = p.length / PLANES;

            final int n = Math.min(count, stride);
            if (n == 0) return 0;
            int[] hits = scratch.hits(n);

            if (n >= NATIVE_MIN_BOXES && NativeBridge.isAabbAvailable()) {
                query[6] = stride;
                query[7] = hits.length;
                try {
                    int found = NativeBridge.aabbFilter(p, query, hits, n);
                    if (found >= 0 && found <= n) return found;
                } catch (Throwable t) {
                    NativeBridge.disable("native AABB filter threw; disabling native backend", t);
                }
            }

            final double qMinX = query[0], qMinY = query[1], qMinZ = query[2];
            final double qMaxX = query[3], qMaxY = query[4], qMaxZ = query[5];
            int found = 0;
            for (int i = 0; i < n; i++) {
                if (p[i] < qMaxX && p[3 * stride + i] > qMinX
                    && p[stride + i] < qMaxY && p[4 * stride + i] > qMinY
                    && p[2 * stride + i] < qMaxZ && p[5 * stride + i] > qMinZ) {
                    hits[found++] = i;
                }
            }
            return found;
        }
    }

    void add(E entity, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (placements.containsKey(entity) || oversized.contains(entity)) return;
        insert(entity, minX, minY, minZ, maxX, maxY, maxZ);
    }

    void remove(E entity) {
        oversized.remove(entity);
        Placement placement = placements.get(entity);
        if (placement != null) removePlacement(entity, placement);
    }

    void update(E entity, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        Placement placement = placements.get(entity);
        boolean wasOversized = placement == null && oversized.contains(entity);
        if (placement == null && !wasOversized) return;

        if (!isFiniteBox(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (hasNaN(minX, minY, minZ, maxX, maxY, maxZ)) {
                if (wasOversized) {
                    oversized.remove(entity);
                } else {
                    removePlacement(entity, placement);
                }
                return;
            }
            if (placement != null) {
                removePlacement(entity, placement);
                oversized.add(entity);
            }
            return;
        }
        int x0 = cell(minX), x1 = cell(maxX), z0 = cell(minZ), z1 = cell(maxZ);
        boolean tooLarge = exceedsCellBudget(x0, x1, z0, z1, MAX_ENTITY_CELLS);

        if (wasOversized) {
            if (tooLarge) return;
            oversized.remove(entity);
            insert(entity, minX, minY, minZ, maxX, maxY, maxZ);
            return;
        }

        if (tooLarge) {
            removePlacement(entity, placement);
            oversized.add(entity);
            return;
        }
        if (placement.sameRange(x0, z0, x1, z1)) {
            int k = 0;
            for (int i = 0; i <= x1 - x0; i++) {
                for (int j = 0; j <= z1 - z0; j++) {
                    buckets.get(key(x0 + i, z0 + j)).write(placement.slots[k++], minX, minY, minZ, maxX, maxY, maxZ);
                }
            }
            return;
        }
        removePlacement(entity, placement);
        insert(entity, minX, minY, minZ, maxX, maxY, maxZ);
    }

    boolean collect(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                    List<E> out) {
        if (!isFiniteBox(minX, minY, minZ, maxX, maxY, maxZ)) return false;
        int x0 = cell(minX), x1 = cell(maxX), z0 = cell(minZ), z1 = cell(maxZ);
        if (exceedsCellBudget(x0, x1, z0, z1, MAX_QUERY_CELLS)) return false;

        Scratch scratch = null;
        double[] query = null;

        for (long lx = x0; lx <= x1; lx++) {
            int x = (int) lx;
            for (long lz = z0; lz <= z1; lz++) {
                int z = (int) lz;
                Bucket bucket = buckets.get(key(x, z));
                if (bucket == null) continue;
                int n = bucket.count;
                if (n == 0) continue;
                if (n < NATIVE_MIN_BOXES) {
                    final double[] p = bucket.planes;
                    final int stride = p.length / PLANES;
                    final int limit = Math.min(n, stride);
                    final Placement[] places = bucket.places;
                    final Object[] owners = bucket.owners;
                    for (int i = 0; i < limit; i++) {
                        if (p[i] < maxX && p[3 * stride + i] > minX
                            && p[stride + i] < maxY && p[4 * stride + i] > minY
                            && p[2 * stride + i] < maxZ && p[5 * stride + i] > minZ) {
                            Placement placement = places[i];
                            if (Math.max(placement.minCx, x0) == x && Math.max(placement.minCz, z0) == z) {
                                @SuppressWarnings("unchecked")
                                E entity = (E) owners[i];
                                out.add(entity);
                            }
                        }
                    }
                    continue;
                }
                if (scratch == null) {
                    scratch = SCRATCH.get();
                    query = scratch.query;
                    query[0] = minX;
                    query[1] = minY;
                    query[2] = minZ;
                    query[3] = maxX;
                    query[4] = maxY;
                    query[5] = maxZ;
                }
                int found = bucket.filter(query, scratch);
                int[] hits = scratch.hits;
                for (int k = 0; k < found; k++) {
                    int slot = hits[k];
                    Placement placement = bucket.places[slot];
                    if (Math.max(placement.minCx, x0) == x && Math.max(placement.minCz, z0) == z) {
                        @SuppressWarnings("unchecked")
                        E entity = (E) bucket.owners[slot];
                        out.add(entity);
                    }
                }
            }
        }
        if (!oversized.isEmpty()) out.addAll(oversized);
        return true;
    }

    int anyMatch(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                 Predicate<E> matcher) {
        if (!isFiniteBox(minX, minY, minZ, maxX, maxY, maxZ)) return -1;
        int x0 = cell(minX), x1 = cell(maxX), z0 = cell(minZ), z1 = cell(maxZ);
        if (exceedsCellBudget(x0, x1, z0, z1, MAX_QUERY_CELLS)) return -1;

        if (!oversized.isEmpty()) {
            for (E entity : oversized) {
                if (matcher.test(entity)) return 1;
            }
        }

        Scratch scratch = null;
        double[] query = null;

        for (long lx = x0; lx <= x1; lx++) {
            int x = (int) lx;
            for (long lz = z0; lz <= z1; lz++) {
                int z = (int) lz;
                Bucket bucket = buckets.get(key(x, z));
                if (bucket == null) continue;
                int n = bucket.count;
                if (n == 0) continue;
                if (n < NATIVE_MIN_BOXES) {
                    final double[] p = bucket.planes;
                    final int stride = p.length / PLANES;
                    final int limit = Math.min(n, stride);
                    final Placement[] places = bucket.places;
                    final Object[] owners = bucket.owners;
                    for (int i = 0; i < limit; i++) {
                        if (p[i] < maxX && p[3 * stride + i] > minX
                            && p[stride + i] < maxY && p[4 * stride + i] > minY
                            && p[2 * stride + i] < maxZ && p[5 * stride + i] > minZ) {
                            Placement placement = places[i];
                            if (Math.max(placement.minCx, x0) == x && Math.max(placement.minCz, z0) == z) {
                                @SuppressWarnings("unchecked")
                                E entity = (E) owners[i];
                                if (matcher.test(entity)) return 1;
                            }
                        }
                    }
                    continue;
                }
                if (scratch == null) {
                    scratch = SCRATCH.get();
                    query = scratch.query;
                    query[0] = minX;
                    query[1] = minY;
                    query[2] = minZ;
                    query[3] = maxX;
                    query[4] = maxY;
                    query[5] = maxZ;
                }
                int found = bucket.filter(query, scratch);
                int[] hits = scratch.hits;
                for (int k = 0; k < found; k++) {
                    int slot = hits[k];
                    Placement placement = bucket.places[slot];
                    if (Math.max(placement.minCx, x0) == x && Math.max(placement.minCz, z0) == z) {
                        @SuppressWarnings("unchecked")
                        E entity = (E) bucket.owners[slot];
                        if (matcher.test(entity)) return 1;
                    }
                }
            }
        }
        return 0;
    }

    private void insert(E entity, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (!isFiniteBox(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (!hasNaN(minX, minY, minZ, maxX, maxY, maxZ)) {
                oversized.add(entity);
            }
            return;
        }
        int x0 = cell(minX), x1 = cell(maxX), z0 = cell(minZ), z1 = cell(maxZ);
        if (exceedsCellBudget(x0, x1, z0, z1, MAX_ENTITY_CELLS)) {
            oversized.add(entity);
            return;
        }
        Placement placement = new Placement(x0, z0, x1, z1);
        int k = 0;

        for (int i = 0; i <= x1 - x0; i++) {
            for (int j = 0; j <= z1 - z0; j++) {
                int x = x0 + i;
                int z = z0 + j;
                long key = key(x, z);
                Bucket bucket = buckets.get(key);
                if (bucket == null) {
                    bucket = new Bucket(x, z);
                    buckets.put(key, bucket);
                }
                placement.slots[k++] = bucket.append(entity, placement, minX, minY, minZ, maxX, maxY, maxZ);
            }
        }
        placements.put(entity, placement);
    }

    private void removePlacement(E entity, Placement placement) {
        int k = 0;
        for (int i = 0; i <= placement.maxCx - placement.minCx; i++) {
            for (int j = 0; j <= placement.maxCz - placement.minCz; j++) {
                long key = key(placement.minCx + i, placement.minCz + j);
                Bucket bucket = buckets.get(key);
                bucket.removeAt(placement.slots[k++]);
                if (bucket.count == 0) buckets.remove(key);
            }
        }
        placements.remove(entity);
    }

    private static boolean isFiniteBox(double minX, double minY, double minZ,
                                       double maxX, double maxY, double maxZ) {
        return Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
            && Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ);
    }

    private static boolean hasNaN(double minX, double minY, double minZ,
                                  double maxX, double maxY, double maxZ) {
        return Double.isNaN(minX) || Double.isNaN(minY) || Double.isNaN(minZ)
            || Double.isNaN(maxX) || Double.isNaN(maxY) || Double.isNaN(maxZ);
    }

    private static boolean exceedsCellBudget(int x0, int x1, int z0, int z1, int maxCells) {
        long width = (long) x1 - x0 + 1L;
        long depth = (long) z1 - z0 + 1L;
        return width <= 0L || depth <= 0L
            || width > maxCells || depth > maxCells
            || width * depth > maxCells;
    }

    private static int cell(double value) {
        return (int) Math.floor(value / (1 << CELL_SHIFT));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }
}
