package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import java.util.Map;
import java.util.function.Function;

public final class FastAttributeInstanceMap<K, V> extends Object2ObjectOpenHashMap<K, V> {
    private Object[] fastKeys;
    private Object[] fastVals;
    private boolean hasNonIdKey;

    public FastAttributeInstanceMap() {
        super(4);
    }

    private void cachePut(K k, V v) {
        int id = AttributeIdAccess.idOf(k);
        if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY) {
            Object[] fk = this.fastKeys;
            if (fk == null) {
                fk = new Object[AttributeIdAccess.FAST_CAPACITY];
                this.fastKeys = fk;
                this.fastVals = new Object[AttributeIdAccess.FAST_CAPACITY];
            }
            Object existing = fk[id];
            if (existing == null || existing == k) {
                fk[id] = k;
                this.fastVals[id] = v;
                return;
            }
        }
        this.hasNonIdKey = true;
    }

    private void rebuildFast() {
        this.hasNonIdKey = false;
        if (this.isEmpty()) {
            if (this.fastKeys != null) {
                java.util.Arrays.fill(this.fastKeys, null);
                java.util.Arrays.fill(this.fastVals, null);
            }
            return;
        }
        if (this.fastKeys != null) {
            java.util.Arrays.fill(this.fastKeys, null);
            java.util.Arrays.fill(this.fastVals, null);
        }
        for (Map.Entry<K, V> e : super.object2ObjectEntrySet()) {
            cachePut(e.getKey(), e.getValue());
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public V get(Object k) {
        if (this.size == 0) return null;
        Object[] fk = this.fastKeys;
        if (fk != null) {
            int id = AttributeIdAccess.idOf(k);
            if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY) {
                Object stored = fk[id];
                if (stored == k) {
                    return (V) this.fastVals[id];
                }
                if (stored == null && !this.hasNonIdKey) {
                    return null;
                }
            }
        }
        return super.get(k);
    }

    @Override
    public V put(K k, V v) {
        V prev = super.put(k, v);
        if (v != null) {
            cachePut(k, v);
        } else {
            rebuildFast();
        }
        return prev;
    }

    @Override
    @SuppressWarnings("unchecked")
    public V computeIfAbsent(K k, Function<? super K, ? extends V> mappingFunction) {
        if (this.size != 0) {
            Object[] fk = this.fastKeys;
            if (fk != null) {
                int id = AttributeIdAccess.idOf(k);
                if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY && fk[id] == k) {
                    V existing = (V) this.fastVals[id];
                    if (existing != null) return existing;
                }
            }
        }
        V v = super.computeIfAbsent(k, mappingFunction);
        if (v != null) {
            cachePut(k, v);
        }
        return v;
    }

    @Override
    public void putAll(Map<? extends K, ? extends V> m) {
        super.putAll(m);
        rebuildFast();
    }

    @Override
    public V remove(Object k) {
        V prev = super.remove(k);
        if (prev != null) {
            rebuildFast();
        }
        return prev;
    }

    @Override
    public void clear() {
        super.clear();
        this.hasNonIdKey = false;
        if (this.fastKeys != null) {
            java.util.Arrays.fill(this.fastKeys, null);
            java.util.Arrays.fill(this.fastVals, null);
        }
    }
}
