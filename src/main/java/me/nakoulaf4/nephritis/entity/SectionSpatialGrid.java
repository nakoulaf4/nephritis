package me.nakoulaf4.nephritis.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;

public final class SectionSpatialGrid {
    public interface EntityGridHandle {
        SectionSpatialGrid nephritis$getSectionGrid();
        void nephritis$setSectionGrid(SectionSpatialGrid grid);
        int nephritis$getSectionSlot();
        void nephritis$setSectionSlot(int slot);
    }

    public static final int PROMOTE_THRESHOLD = 24;
    private static final int GRID_DIM = 8;
    private static final int NUM_CELLS = GRID_DIM * GRID_DIM; // 64 cells of 2x2 blocks
    private static final int PACKED_OVERFLOW = -1;

    private Entity[] matchScratch = new Entity[32];

    private final int secMinX;
    private final int secMinZ;

    private int size;
    private int cap;
    private Entity[] entities;
    private EntityType<?>[] types;
    private double[] minX, minY, minZ, maxX, maxY, maxZ;
    private int[] packedBounds; // minCx | (maxCx<<4) | (minCz<<8) | (maxCz<<12), or -1 if overflow
    private int[] seenStamp;

    // Doubly-linked intrusive lists per cell (up to 4 nodes per slot: nodeId = (slot << 2) + k)
    private final int[] cellHead = new int[NUM_CELLS];
    private int[] nodeNext;
    private int[] nodePrev;
    private byte[] nodeCell;

    // Overflow slots (huge entities >2x2 cells, out-of-section bounds, or non-vanilla subclasses)
    private int[] overflowSlots = new int[8];
    private int[] overflowPos; // slot -> index in overflowSlots, or -1
    private int overflowSize;

    private int stamp = 1;
    private int queryDepth;

    public SectionSpatialGrid(int secMinX, int secMinZ, int initialCap) {
        this.secMinX = secMinX;
        this.secMinZ = secMinZ;
        int c = Math.max(32, initialCap);
        this.cap = c;
        this.entities = new Entity[c];
        this.types = new EntityType<?>[c];
        this.minX = new double[c];
        this.minY = new double[c];
        this.minZ = new double[c];
        this.maxX = new double[c];
        this.maxY = new double[c];
        this.maxZ = new double[c];
        this.packedBounds = new int[c];
        this.seenStamp = new int[c];
        this.overflowPos = new int[c];
        Arrays.fill(this.overflowPos, -1);
        Arrays.fill(this.cellHead, -1);
        this.nodeNext = new int[c << 2];
        this.nodePrev = new int[c << 2];
        this.nodeCell = new byte[c << 2];
        Arrays.fill(this.nodeNext, -1);
        Arrays.fill(this.nodePrev, -1);
        Arrays.fill(this.nodeCell, (byte) -1);
    }

    public static boolean isEligibleEntity(Object obj) {
        if (!(obj instanceof Entity e)) return false;
        if (!(e.level() instanceof ServerLevel sl)) return false;
        return sl.getServer().isSameThread();
    }

    public int size() {
        return size;
    }

    public void add(Entity entity) {
        if (entity == null) return;
        EntityGridHandle handle = (EntityGridHandle) entity;
        SectionSpatialGrid oldGrid = handle.nephritis$getSectionGrid();
        if (oldGrid == this) {
            int existingSlot = handle.nephritis$getSectionSlot();
            if (existingSlot >= 0 && existingSlot < size && entities[existingSlot] == entity) {
                onBoundsChanged(existingSlot, entity.getBoundingBox());
                return;
            }
        } else if (oldGrid != null) {
            oldGrid.remove(entity);
        }

        int slot = size++;
        if (slot >= cap) grow();

        AABB box = entity.getBoundingBox();
        entities[slot] = entity;
        types[slot] = entity.getType();
        minX[slot] = box.minX;
        minY[slot] = box.minY;
        minZ[slot] = box.minZ;
        maxX[slot] = box.maxX;
        maxY[slot] = box.maxY;
        maxZ[slot] = box.maxZ;
        seenStamp[slot] = 0;
        overflowPos[slot] = -1;
        int base = slot << 2;
        nodeCell[base] = -1;
        nodeCell[base + 1] = -1;
        nodeCell[base + 2] = -1;
        nodeCell[base + 3] = -1;

        handle.nephritis$setSectionGrid(this);
        handle.nephritis$setSectionSlot(slot);

        int packed = computePacked(entity, box);
        packedBounds[slot] = packed;
        if (packed == PACKED_OVERFLOW) {
            addOverflow(slot);
        } else {
            linkCells(slot, packed);
        }
    }

    public void remove(Entity entity) {
        if (entity == null) return;
        EntityGridHandle handle = (EntityGridHandle) entity;
        if (handle.nephritis$getSectionGrid() != this) return;
        int slot = handle.nephritis$getSectionSlot();
        handle.nephritis$setSectionGrid(null);
        handle.nephritis$setSectionSlot(-1);
        if (slot < 0 || slot >= size || entities[slot] != entity) return;

        // Unlink slot from cells or overflow
        if (packedBounds[slot] == PACKED_OVERFLOW) {
            removeOverflow(slot);
        } else {
            unlinkCells(slot);
        }

        int last = --size;
        if (slot < last) {
            // Unlink last from its cells/overflow before relocating to `slot`
            int lastPacked = packedBounds[last];
            if (lastPacked == PACKED_OVERFLOW) {
                removeOverflow(last);
            } else {
                unlinkCells(last);
            }

            Entity moved = entities[last];
            entities[slot] = moved;
            types[slot] = types[last];
            minX[slot] = minX[last];
            minY[slot] = minY[last];
            minZ[slot] = minZ[last];
            maxX[slot] = maxX[last];
            maxY[slot] = maxY[last];
            maxZ[slot] = maxZ[last];
            packedBounds[slot] = lastPacked;
            seenStamp[slot] = 0;
            overflowPos[slot] = -1;

            ((EntityGridHandle) moved).nephritis$setSectionSlot(slot);
            if (lastPacked == PACKED_OVERFLOW) {
                addOverflow(slot);
            } else {
                linkCells(slot, lastPacked);
            }
        }
        entities[last] = null;
        types[last] = null;
        overflowPos[last] = -1;
    }

    public void clearAll() {
        for (int i = 0; i < size; i++) {
            Entity e = entities[i];
            if (e != null) {
                EntityGridHandle h = (EntityGridHandle) e;
                if (h.nephritis$getSectionGrid() == this) {
                    h.nephritis$setSectionGrid(null);
                    h.nephritis$setSectionSlot(-1);
                }
                entities[i] = null;
                types[i] = null;
            }
        }
        size = 0;
        overflowSize = 0;
        Arrays.fill(cellHead, -1);
    }

    public void onBoundsChanged(int slot, AABB box) {
        if (slot < 0 || slot >= size || box == null) return;
        minX[slot] = box.minX;
        minY[slot] = box.minY;
        minZ[slot] = box.minZ;
        maxX[slot] = box.maxX;
        maxY[slot] = box.maxY;
        maxZ[slot] = box.maxZ;
        int oldPacked = packedBounds[slot];
        int newPacked = computePacked(entities[slot], box);
        if (newPacked == oldPacked) return;
        if (oldPacked == PACKED_OVERFLOW) {
            removeOverflow(slot);
        } else {
            unlinkCells(slot);
        }
        packedBounds[slot] = newPacked;
        if (newPacked == PACKED_OVERFLOW) {
            addOverflow(slot);
        } else {
            linkCells(slot, newPacked);
        }
    }

    @SuppressWarnings("unchecked")
    public <T> AbortableIterationConsumer.Continuation queryRaw(AABB box, AbortableIterationConsumer<T> consumer) {
        if (queryDepth > 0 || size == 0) return null;
        double qMinX = box.minX, qMinY = box.minY, qMinZ = box.minZ;
        double qMaxX = box.maxX, qMaxY = box.maxY, qMaxZ = box.maxZ;

        int cMinX = clampCell((Mth.floor(qMinX) - secMinX) >> 1);
        int cMaxX = clampCell((Mth.floor(qMaxX) - secMinX) >> 1);
        int cMinZ = clampCell((Mth.floor(qMinZ) - secMinZ) >> 1);
        int cMaxZ = clampCell((Mth.floor(qMaxZ) - secMinZ) >> 1);
        int cellCount = (cMaxX - cMinX + 1) * (cMaxZ - cMinZ + 1);

        Entity[] matches = this.matchScratch;
        int mCount = 0;

        queryDepth++;
        try {
            if (cellCount >= 36) {
                for (int s = 0; s < size; s++) {
                    if (intersectsSlot(s, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (mCount == matches.length) matches = growScratch();
                        matches[mCount++] = entities[s];
                    }
                }
            } else if (cellCount == 1) {
                int cell = (cMinZ << 3) | cMinX;
                for (int node = cellHead[cell]; node != -1; node = nodeNext[node]) {
                    int s = node >>> 2;
                    if (intersectsSlot(s, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (mCount == matches.length) matches = growScratch();
                        matches[mCount++] = entities[s];
                    }
                }
                for (int i = 0; i < overflowSize; i++) {
                    int s = overflowSlots[i];
                    if (intersectsLive(entities[s], qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (mCount == matches.length) matches = growScratch();
                        matches[mCount++] = entities[s];
                    }
                }
            } else {
                int st = nextStamp();
                for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                    int row = cz << 3;
                    for (int cx = cMinX; cx <= cMaxX; cx++) {
                        for (int node = cellHead[row | cx]; node != -1; node = nodeNext[node]) {
                            int s = node >>> 2;
                            if (seenStamp[s] == st) continue;
                            seenStamp[s] = st;
                            if (intersectsSlot(s, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                                if (mCount == matches.length) matches = growScratch();
                                matches[mCount++] = entities[s];
                            }
                        }
                    }
                }
                for (int i = 0; i < overflowSize; i++) {
                    int s = overflowSlots[i];
                    if (intersectsLive(entities[s], qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (mCount == matches.length) matches = growScratch();
                        matches[mCount++] = entities[s];
                    }
                }
            }
        } finally {
            queryDepth--;
        }

        AbortableIterationConsumer.Continuation res = AbortableIterationConsumer.Continuation.CONTINUE;
        for (int i = 0; i < mCount; i++) {
            Entity e = matches[i];
            matches[i] = null;
            if (res == AbortableIterationConsumer.Continuation.CONTINUE && e != null) {
                if (consumer.accept((T) e).shouldAbort()) {
                    res = AbortableIterationConsumer.Continuation.ABORT;
                }
            }
        }
        return res;
    }

    @SuppressWarnings("unchecked")
    public <T, U extends T> AbortableIterationConsumer.Continuation queryTyped(
        EntityTypeTest<T, U> filter, AABB box, AbortableIterationConsumer<? super U> consumer
    ) {
        if (queryDepth > 0 || size == 0) return null;
        double qMinX = box.minX, qMinY = box.minY, qMinZ = box.minZ;
        double qMaxX = box.maxX, qMaxY = box.maxY, qMaxZ = box.maxZ;

        EntityType<?> exactType = (filter instanceof EntityType<?> et) ? et : null;

        int cMinX = clampCell((Mth.floor(qMinX) - secMinX) >> 1);
        int cMaxX = clampCell((Mth.floor(qMaxX) - secMinX) >> 1);
        int cMinZ = clampCell((Mth.floor(qMinZ) - secMinZ) >> 1);
        int cMaxZ = clampCell((Mth.floor(qMaxZ) - secMinZ) >> 1);
        int cellCount = (cMaxX - cMinX + 1) * (cMaxZ - cMinZ + 1);

        Entity[] matches = this.matchScratch;
        int mCount = 0;

        queryDepth++;
        try {
            if (cellCount >= 36) {
                for (int s = 0; s < size; s++) {
                    if (exactType != null && types[s] != exactType) continue;
                    if (intersectsSlot(s, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        Entity e = entities[s];
                        if (exactType != null || filter.tryCast((T) e) != null) {
                            if (mCount == matches.length) matches = growScratch();
                            matches[mCount++] = e;
                        }
                    }
                }
            } else if (cellCount == 1) {
                int cell = (cMinZ << 3) | cMinX;
                for (int node = cellHead[cell]; node != -1; node = nodeNext[node]) {
                    int s = node >>> 2;
                    if (exactType != null && types[s] != exactType) continue;
                    if (intersectsSlot(s, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        Entity e = entities[s];
                        if (exactType != null || filter.tryCast((T) e) != null) {
                            if (mCount == matches.length) matches = growScratch();
                            matches[mCount++] = e;
                        }
                    }
                }
                for (int i = 0; i < overflowSize; i++) {
                    int s = overflowSlots[i];
                    if (exactType != null && types[s] != exactType) continue;
                    Entity e = entities[s];
                    if (intersectsLive(e, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (exactType != null || filter.tryCast((T) e) != null) {
                            if (mCount == matches.length) matches = growScratch();
                            matches[mCount++] = e;
                        }
                    }
                }
            } else {
                int st = nextStamp();
                for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                    int row = cz << 3;
                    for (int cx = cMinX; cx <= cMaxX; cx++) {
                        for (int node = cellHead[row | cx]; node != -1; node = nodeNext[node]) {
                            int s = node >>> 2;
                            if (seenStamp[s] == st) continue;
                            seenStamp[s] = st;
                            if (exactType != null && types[s] != exactType) continue;
                            if (intersectsSlot(s, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                                Entity e = entities[s];
                                if (exactType != null || filter.tryCast((T) e) != null) {
                                    if (mCount == matches.length) matches = growScratch();
                                    matches[mCount++] = e;
                                }
                            }
                        }
                    }
                }
                for (int i = 0; i < overflowSize; i++) {
                    int s = overflowSlots[i];
                    if (exactType != null && types[s] != exactType) continue;
                    Entity e = entities[s];
                    if (intersectsLive(e, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (exactType != null || filter.tryCast((T) e) != null) {
                            if (mCount == matches.length) matches = growScratch();
                            matches[mCount++] = e;
                        }
                    }
                }
            }
        } finally {
            queryDepth--;
        }

        AbortableIterationConsumer.Continuation res = AbortableIterationConsumer.Continuation.CONTINUE;
        for (int i = 0; i < mCount; i++) {
            Entity e = matches[i];
            matches[i] = null;
            if (res == AbortableIterationConsumer.Continuation.CONTINUE && e != null) {
                U cast = (exactType != null) ? (U) e : filter.tryCast((T) e);
                if (cast != null && consumer.accept(cast).shouldAbort()) {
                    res = AbortableIterationConsumer.Continuation.ABORT;
                }
            }
        }
        return res;
    }

    private boolean intersectsSlot(int s, double qMinX, double qMinY, double qMinZ,
                                   double qMaxX, double qMaxY, double qMaxZ) {
        return minX[s] < qMaxX && maxX[s] > qMinX
            && minY[s] < qMaxY && maxY[s] > qMinY
            && minZ[s] < qMaxZ && maxZ[s] > qMinZ;
    }

    private static boolean intersectsLive(Entity e, double qMinX, double qMinY, double qMinZ,
                                          double qMaxX, double qMaxY, double qMaxZ) {
        if (e == null) return false;
        AABB b = e.getBoundingBox();
        return b.minX < qMaxX && b.maxX > qMinX
            && b.minY < qMaxY && b.maxY > qMinY
            && b.minZ < qMaxZ && b.maxZ > qMinZ;
    }

    private int computePacked(Entity entity, AABB box) {
        if (entity == null || !EntityQueryIndex.isVanillaEntityClass(entity.getClass())) {
            return PACKED_OVERFLOW;
        }
        int cMinX = clampCell((Mth.floor(box.minX) - secMinX) >> 1);
        int cMaxX = clampCell((Mth.floor(box.maxX) - secMinX) >> 1);
        int cMinZ = clampCell((Mth.floor(box.minZ) - secMinZ) >> 1);
        int cMaxZ = clampCell((Mth.floor(box.maxZ) - secMinZ) >> 1);
        if ((cMaxX - cMinX) > 1 || (cMaxZ - cMinZ) > 1) {
            return PACKED_OVERFLOW;
        }
        return cMinX | (cMaxX << 4) | (cMinZ << 8) | (cMaxZ << 12);
    }

    private static int clampCell(int c) {
        if (c < 0) return 0;
        if (c >= GRID_DIM) return GRID_DIM - 1;
        return c;
    }

    private void linkCells(int slot, int packed) {
        int cMinX = packed & 0xF;
        int cMaxX = (packed >>> 4) & 0xF;
        int cMinZ = (packed >>> 8) & 0xF;
        int cMaxZ = (packed >>> 12) & 0xF;
        int node = slot << 2;
        for (int cz = cMinZ; cz <= cMaxZ; cz++) {
            int row = cz << 3;
            for (int cx = cMinX; cx <= cMaxX; cx++) {
                int cell = row | cx;
                int oldHead = cellHead[cell];
                nodeCell[node] = (byte) cell;
                nodePrev[node] = -1;
                nodeNext[node] = oldHead;
                if (oldHead != -1) nodePrev[oldHead] = node;
                cellHead[cell] = node;
                node++;
            }
        }
        int end = (slot << 2) + 4;
        while (node < end) {
            nodeCell[node++] = -1;
        }
    }

    private void unlinkCells(int slot) {
        int base = slot << 2;
        for (int k = 0; k < 4; k++) {
            int node = base + k;
            int cell = nodeCell[node];
            if (cell < 0) break;
            int prev = nodePrev[node];
            int next = nodeNext[node];
            if (prev != -1) {
                nodeNext[prev] = next;
            } else {
                cellHead[cell] = next;
            }
            if (next != -1) {
                nodePrev[next] = prev;
            }
            nodeCell[node] = -1;
            nodePrev[node] = -1;
            nodeNext[node] = -1;
        }
    }

    private void addOverflow(int slot) {
        if (overflowPos[slot] >= 0) return;
        if (overflowSize == overflowSlots.length) {
            overflowSlots = Arrays.copyOf(overflowSlots, overflowSlots.length << 1);
        }
        overflowPos[slot] = overflowSize;
        overflowSlots[overflowSize++] = slot;
    }

    private void removeOverflow(int slot) {
        int idx = overflowPos[slot];
        if (idx < 0) return;
        int lastIdx = --overflowSize;
        if (idx < lastIdx) {
            int movedSlot = overflowSlots[lastIdx];
            overflowSlots[idx] = movedSlot;
            overflowPos[movedSlot] = idx;
        }
        overflowPos[slot] = -1;
    }

    private int nextStamp() {
        int next = ++stamp;
        if (next == 0) {
            Arrays.fill(seenStamp, 0, size, 0);
            stamp = 1;
            return 1;
        }
        return next;
    }

    private Entity[] growScratch() {
        this.matchScratch = Arrays.copyOf(this.matchScratch, this.matchScratch.length << 1);
        return this.matchScratch;
    }

    private void grow() {
        int newCap = cap << 1;
        entities = Arrays.copyOf(entities, newCap);
        types = Arrays.copyOf(types, newCap);
        minX = Arrays.copyOf(minX, newCap);
        minY = Arrays.copyOf(minY, newCap);
        minZ = Arrays.copyOf(minZ, newCap);
        maxX = Arrays.copyOf(maxX, newCap);
        maxY = Arrays.copyOf(maxY, newCap);
        maxZ = Arrays.copyOf(maxZ, newCap);
        packedBounds = Arrays.copyOf(packedBounds, newCap);
        seenStamp = Arrays.copyOf(seenStamp, newCap);
        int oldCap = cap;
        overflowPos = Arrays.copyOf(overflowPos, newCap);
        Arrays.fill(overflowPos, oldCap, newCap, -1);
        nodeNext = Arrays.copyOf(nodeNext, newCap << 2);
        nodePrev = Arrays.copyOf(nodePrev, newCap << 2);
        nodeCell = Arrays.copyOf(nodeCell, newCap << 2);
        Arrays.fill(nodeNext, oldCap << 2, newCap << 2, -1);
        Arrays.fill(nodePrev, oldCap << 2, newCap << 2, -1);
        Arrays.fill(nodeCell, oldCap << 2, newCap << 2, (byte) -1);
        cap = newCap;
    }
}
