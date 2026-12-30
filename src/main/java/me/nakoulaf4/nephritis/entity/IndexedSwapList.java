package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * RandomAccess List with O(1) swap-remove for dense ClassInstanceMultiMap buckets.
 * Stays as a compact array with zero map overhead for sparse sections (< 16 elements)
 * and promotes to a Reference2IntOpenHashMap index once >= 16 unique elements are present.
 */
public final class IndexedSwapList<T> extends AbstractList<T> implements RandomAccess {
    private static final int INDEX_THRESHOLD = 16;

    private Object[] data;
    private int size;
    private Reference2IntOpenHashMap<Object> index;
    private boolean hasDuplicates;

    public IndexedSwapList() {
        this.data = new Object[4];
    }

    @Override
    public int size() {
        return this.size;
    }

    @Override
    public boolean isEmpty() {
        return this.size == 0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public T get(int idx) {
        if (idx < 0 || idx >= this.size) {
            throw new IndexOutOfBoundsException(idx);
        }
        return (T) this.data[idx];
    }

    @Override
    public boolean contains(Object o) {
        if (this.size == 0) return false;
        Reference2IntOpenHashMap<Object> map = this.index;
        if (map != null) {
            return map.containsKey(o);
        }
        Object[] d = this.data;
        for (int i = 0, n = this.size; i < n; i++) {
            Object cur = d[i];
            if (cur == o || (o != null && o.equals(cur))) return true;
        }
        return false;
    }

    @Override
    public boolean add(T element) {
        int n = this.size;
        Object[] d = this.data;
        if (n == d.length) {
            d = Arrays.copyOf(d, Math.max(4, n << 1));
            this.data = d;
        }
        d[n] = element;
        this.size = n + 1;
        this.modCount++;

        Reference2IntOpenHashMap<Object> map = this.index;
        if (map != null) {
            if (element == null || map.containsKey(element)) {
                this.hasDuplicates = true;
                this.index = null;
            } else {
                map.put(element, n);
            }
        } else if (!this.hasDuplicates && this.size >= INDEX_THRESHOLD) {
            buildIndex();
        }
        return true;
    }

    @Override
    public boolean remove(Object o) {
        int n = this.size;
        if (n == 0) return false;
        Reference2IntOpenHashMap<Object> map = this.index;
        if (map != null) {
            int idx = map.removeInt(o);
            if (idx < 0) return false;
            swapRemoveAt(idx, map);
            return true;
        }
        Object[] d = this.data;
        for (int i = 0; i < n; i++) {
            Object cur = d[i];
            if (cur == o || (o != null && o.equals(cur))) {
                if (this.hasDuplicates) {
                    removeShiftAt(i);
                } else {
                    swapRemoveAt(i, null);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public T remove(int idx) {
        if (idx < 0 || idx >= this.size) {
            throw new IndexOutOfBoundsException(idx);
        }
        T old = (T) this.data[idx];
        Reference2IntOpenHashMap<Object> map = this.index;
        if (map != null) {
            map.removeInt(old);
            swapRemoveAt(idx, map);
        } else if (this.hasDuplicates) {
            removeShiftAt(idx);
        } else {
            swapRemoveAt(idx, null);
        }
        return old;
    }

    @Override
    @SuppressWarnings("unchecked")
    public T set(int idx, T element) {
        if (idx < 0 || idx >= this.size) {
            throw new IndexOutOfBoundsException(idx);
        }
        T old = (T) this.data[idx];
        this.data[idx] = element;
        Reference2IntOpenHashMap<Object> map = this.index;
        if (map != null) {
            map.removeInt(old);
            if (element == null || map.containsKey(element)) {
                this.hasDuplicates = true;
                this.index = null;
            } else {
                map.put(element, idx);
            }
        }
        return old;
    }

    @Override
    public void clear() {
        int n = this.size;
        if (n == 0) return;
        Arrays.fill(this.data, 0, n, null);
        this.size = 0;
        this.index = null;
        this.hasDuplicates = false;
        this.modCount++;
    }

    private void swapRemoveAt(int idx, Reference2IntOpenHashMap<Object> map) {
        Object[] d = this.data;
        int last = --this.size;
        if (idx != last) {
            Object moved = d[last];
            d[idx] = moved;
            if (map != null) {
                map.put(moved, idx);
            }
        }
        d[last] = null;
        this.modCount++;
        if (map != null && last <= INDEX_THRESHOLD / 2) {
            this.index = null;
        }
    }

    private void removeShiftAt(int idx) {
        int numMoved = this.size - idx - 1;
        if (numMoved > 0) {
            System.arraycopy(this.data, idx + 1, this.data, idx, numMoved);
        }
        this.data[--this.size] = null;
        this.modCount++;
    }

    private void buildIndex() {
        int n = this.size;
        Reference2IntOpenHashMap<Object> map = new Reference2IntOpenHashMap<>(n * 2);
        map.defaultReturnValue(-1);
        Object[] d = this.data;
        for (int i = 0; i < n; i++) {
            Object elem = d[i];
            if (elem == null || map.put(elem, i) != -1) {
                this.hasDuplicates = true;
                return;
            }
        }
        this.index = map;
    }

    @Override
    public int indexOf(Object o) {
        Reference2IntOpenHashMap<Object> map = this.index;
        if (map != null) {
            int idx = map.getInt(o);
            if (idx >= 0) return idx;
        }
        Object[] d = this.data;
        for (int i = 0, n = this.size; i < n; i++) {
            if (Objects.equals(o, d[i])) return i;
        }
        return -1;
    }

    @Override
    public Iterator<T> iterator() {
        return new FastItr();
    }

    private final class FastItr implements Iterator<T> {
        private int cursor;
        private int lastRet = -1;
        private int expectedModCount = modCount;

        @Override
        public boolean hasNext() {
            return cursor < size;
        }

        @Override
        @SuppressWarnings("unchecked")
        public T next() {
            if (modCount != expectedModCount) throw new ConcurrentModificationException();
            int i = cursor;
            if (i >= size) throw new NoSuchElementException();
            cursor = i + 1;
            lastRet = i;
            return (T) data[i];
        }

        @Override
        public void remove() {
            if (lastRet < 0) throw new IllegalStateException();
            if (modCount != expectedModCount) throw new ConcurrentModificationException();
            IndexedSwapList.this.remove(lastRet);
            cursor = lastRet;
            lastRet = -1;
            expectedModCount = modCount;
        }
    }
}
