package me.nakoulaf4.nephritis.entity;

import net.minecraft.world.entity.ai.attributes.Attribute;
//? if >=1.21.1 {
/*import net.minecraft.core.Holder;
*///? }

import java.util.concurrent.atomic.AtomicInteger;

public interface AttributeIdAccess {
    AtomicInteger NEXT_ID = new AtomicInteger(0);
    int FAST_CAPACITY = 64;

    interface HolderAttrIdAccess {
        int nephritis$getHolderAttrId();
    }

    interface SupplierFastValueAccess {
        double nephritis$getFastValue(Object key);
        double nephritis$getFastBaseValue(Object key);
        boolean nephritis$hasFastAttribute(Object key);
    }

    int nephritis$attrId();

    static int idOf(Object key) {
        if (key == null) return -1;
        //? if >=1.21.1 {
        /*if (key.getClass() == Holder.Reference.class) {
            return ((HolderAttrIdAccess) key).nephritis$getHolderAttrId();
        }
        return IdCache.idOfSlow(key);
        *///? } else {
        if (key instanceof Attribute a) {
            return ((AttributeIdAccess) a).nephritis$attrId();
        }
        return -1;
        //? }
    }

    final class IdCache {
        static final int MAX_PROBE = 6;
        private static final int INITIAL_CAP = 256;
        private static final int MAX_CAP = 8192;
        private static final Object LOCK = new Object();
        static volatile IdTable table = new IdTable(INITIAL_CAP);

        private IdCache() {}

        static int idOfSlow(Object key) {
            IdTable t = table;
            Object[] ks = t.keys;
            int mask = t.mask;
            int h = System.identityHashCode(key);
            int slot = (h ^ (h >>> 16)) & mask;
            Object k = ks[slot];
            if (k == key) return t.ids[slot];
            if (k != null) {
                for (int step = 1; step <= MAX_PROBE; step++) {
                    int s = (slot + step) & mask;
                    Object k2 = ks[s];
                    if (k2 == key) return t.ids[s];
                    if (k2 == null) break;
                }
            }
            return resolveAndCache(key);
        }

        static final class IdTable {
            final Object[] keys;
            final int[] ids;
            final int mask;
            final int size;

            IdTable(int cap) {
                this.keys = new Object[cap];
                this.ids = new int[cap];
                this.mask = cap - 1;
                this.size = 0;
            }

            IdTable(Object[] keys, int[] ids, int size) {
                this.keys = keys;
                this.ids = ids;
                this.mask = keys.length - 1;
                this.size = size;
            }
        }

        static int resolveSlow(Object key) {
            //? if >=1.21.1 {
            /*if (key instanceof HolderAttrIdAccess ref) {
                return ref.nephritis$getHolderAttrId();
            }
            *///? }
            if (key instanceof Attribute a) {
                return ((AttributeIdAccess) a).nephritis$attrId();
            }
            //? if >=1.21.1 {
            /*if (key instanceof Holder<?> h && h.isBound() && h.value() instanceof Attribute a) {
                return ((AttributeIdAccess) a).nephritis$attrId();
            }
            *///? }
            return -1;
        }

        static int resolveAndCache(Object key) {
            int id = resolveSlow(key);
            if (id < 0) return -1;
            synchronized (LOCK) {
                IdTable cur = table;
                int existing = lookup(cur, key);
                if (existing >= 0) return existing;
                if (cur.size >= MAX_CAP / 2) return id;
                IdTable next = insert(cur, key, id);
                if (next != null) {
                    table = next;
                }
            }
            return id;
        }

        private static int lookup(IdTable t, Object key) {
            int h = System.identityHashCode(key);
            int slot = (h ^ (h >>> 16)) & t.mask;
            for (int step = 0; step <= MAX_PROBE; step++) {
                int s = (slot + step) & t.mask;
                Object k = t.keys[s];
                if (k == key) return t.ids[s];
                if (k == null) return -1;
            }
            return -1;
        }

        private static IdTable insert(IdTable cur, Object key, int id) {
            int cap = cur.keys.length;
            if ((cur.size + 1) * 2 >= cap) {
                cap <<= 1;
            }
            while (cap <= MAX_CAP) {
                Object[] nk = new Object[cap];
                int[] ni = new int[cap];
                int mask = cap - 1;
                boolean ok = true;
                for (int i = 0; i < cur.keys.length; i++) {
                    Object ek = cur.keys[i];
                    if (ek != null && !place(nk, ni, mask, ek, cur.ids[i])) {
                        ok = false;
                        break;
                    }
                }
                if (ok && place(nk, ni, mask, key, id)) {
                    return new IdTable(nk, ni, cur.size + 1);
                }
                cap <<= 1;
            }
            return null;
        }

        private static boolean place(Object[] keys, int[] ids, int mask, Object key, int id) {
            int h = System.identityHashCode(key);
            int slot = (h ^ (h >>> 16)) & mask;
            for (int step = 0; step <= MAX_PROBE; step++) {
                int s = (slot + step) & mask;
                if (keys[s] == null) {
                    keys[s] = key;
                    ids[s] = id;
                    return true;
                }
            }
            return false;
        }
    }
}
