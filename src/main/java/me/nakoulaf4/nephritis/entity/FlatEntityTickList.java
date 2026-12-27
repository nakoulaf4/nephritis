package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.world.entity.Entity;

import java.util.Arrays;
import java.util.function.Consumer;

public final class FlatEntityTickList {
    private static final int MISSING = -1;

    private final Int2IntOpenHashMap indexById = new Int2IntOpenHashMap(64);
    private Entity[] entities = new Entity[64];
    private int count;
    private int holes;
    private boolean iterating;

    private Entity[] pendingEntities = new Entity[16];
    private boolean[] pendingIsAdd = new boolean[16];
    private int pendingCount;

    public FlatEntityTickList() {
        indexById.defaultReturnValue(MISSING);
    }

    public void add(Entity entity) {
        if (iterating) {
            enqueuePending(entity, true);
            return;
        }
        addDirect(entity);
    }

    public void remove(Entity entity) {
        if (iterating) {
            enqueuePending(entity, false);
            return;
        }
        removeDirect(entity);
    }

    public boolean contains(Entity entity) {
        int id = entity.getId();
        if (iterating && pendingCount > 0) {
            for (int i = pendingCount - 1; i >= 0; i--) {
                if (pendingEntities[i].getId() == id) {
                    return pendingIsAdd[i];
                }
            }
        }
        return indexById.containsKey(id);
    }

    public void forEach(Consumer<Entity> action) {
        if (iterating) {
            throw new UnsupportedOperationException("Only single concurrent iteration supported");
        }
        iterating = true;
        try {
            Entity[] arr = this.entities;
            int end = this.count;
            for (int i = 0; i < end; i++) {
                Entity e = arr[i];
                if (e != null) {
                    action.accept(e);
                }
            }
        } finally {
            iterating = false;
            if (pendingCount > 0) {
                int n = pendingCount;
                pendingCount = 0;
                for (int i = 0; i < n; i++) {
                    Entity e = pendingEntities[i];
                    pendingEntities[i] = null;
                    if (pendingIsAdd[i]) {
                        addDirect(e);
                    } else {
                        removeDirect(e);
                    }
                }
            }
            if (holes > 64 && holes * 4 >= count) {
                compact();
            }
        }
    }

    private void enqueuePending(Entity entity, boolean isAdd) {
        int idx = pendingCount;
        if (idx == pendingEntities.length) {
            int next = idx * 2;
            pendingEntities = Arrays.copyOf(pendingEntities, next);
            pendingIsAdd = Arrays.copyOf(pendingIsAdd, next);
        }
        pendingEntities[idx] = entity;
        pendingIsAdd[idx] = isAdd;
        pendingCount = idx + 1;
    }

    private void addDirect(Entity entity) {
        int id = entity.getId();
        int existing = indexById.get(id);
        if (existing != MISSING) {
            entities[existing] = entity;
            return;
        }
        if (count == entities.length) {
            if (holes > 0 && holes * 4 >= count) {
                compact();
            } else {
                entities = Arrays.copyOf(entities, entities.length * 2);
            }
        }
        int slot = count++;
        entities[slot] = entity;
        indexById.put(id, slot);
    }

    private void removeDirect(Entity entity) {
        int slot = indexById.remove(entity.getId());
        if (slot != MISSING) {
            entities[slot] = null;
            holes++;
        }
    }

    private void compact() {
        Entity[] arr = this.entities;
        int n = this.count;
        int w = 0;
        for (int i = 0; i < n; i++) {
            Entity e = arr[i];
            if (e != null) {
                if (w != i) {
                    arr[w] = e;
                    arr[i] = null;
                    indexById.put(e.getId(), w);
                }
                w++;
            }
        }
        this.count = w;
        this.holes = 0;
    }
}
