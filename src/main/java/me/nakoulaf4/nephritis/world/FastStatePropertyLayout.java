package me.nakoulaf4.nephritis.world;

import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class FastStatePropertyLayout {
    public static final int KIND_OTHER = 0;
    public static final int KIND_BOOL = 1;
    public static final int KIND_INT = 2;
    public static final int KIND_ENUM = 3;

    private static final ConcurrentHashMap<Object, FastStatePropertyLayout> BY_OWNER = new ConcurrentHashMap<>();
    private static final FastStatePropertyLayout EMPTY = new FastStatePropertyLayout(new Property<?>[0]);

    private final Property<?>[] props;
    private final int count;
    private final int minId;
    private final byte[] slotByOffset; // null if span > 512

    // Fallback open-addressed table if span > 512
    private final Property<?>[] tableKeys;
    private final int[] tableSlots;
    private final int tableMask;

    // Fast value-index metadata per property slot (for O(1) setValue)
    public final byte[] propKind;
    public final int[] propMinOrLen;
    public final int[] propMax;

    private FastStatePropertyLayout(Property<?>[] props) {
        this.props = props;
        this.count = props.length;
        this.propKind = new byte[count];
        this.propMinOrLen = new int[count];
        this.propMax = new int[count];

        if (count == 0) {
            this.minId = 0;
            this.slotByOffset = new byte[0];
            this.tableKeys = new Property<?>[1];
            this.tableSlots = new int[] { -1 };
            this.tableMask = 0;
            return;
        }

        int lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            Property<?> p = props[i];
            int id = ((PropertyIdAccess) p).nephritis$propId();
            if (id < lo) lo = id;
            if (id > hi) hi = id;

            if (p instanceof BooleanProperty) {
                propKind[i] = KIND_BOOL;
                propMinOrLen[i] = 2;
            } else if (p instanceof IntegerProperty) {
                Collection<Integer> vals = ((IntegerProperty) p).getPossibleValues();
                int mn = Integer.MAX_VALUE, mx = Integer.MIN_VALUE;
                for (Integer v : vals) {
                    int iv = v;
                    if (iv < mn) mn = iv;
                    if (iv > mx) mx = iv;
                }
                if (mn <= mx && (mx - mn) < 64 && vals.size() == (mx - mn + 1)) {
                    propKind[i] = KIND_INT;
                    propMinOrLen[i] = mn;
                    propMax[i] = mx;
                }
            } else if (p instanceof EnumProperty<?>) {
                Class<?> vc = p.getValueClass();
                Object[] consts = vc.getEnumConstants();
                if (consts != null && consts.length > 0 && consts.length <= 64) {
                    propKind[i] = KIND_ENUM;
                    propMinOrLen[i] = consts.length;
                }
            }
        }

        int span = hi - lo + 1;
        if (span > 0 && span <= 512 && count <= 120) {
            this.minId = lo;
            this.slotByOffset = new byte[span];
            Arrays.fill(this.slotByOffset, (byte) -1);
            for (int i = 0; i < count; i++) {
                int id = ((PropertyIdAccess) props[i]).nephritis$propId();
                this.slotByOffset[id - lo] = (byte) i;
            }
            this.tableKeys = null;
            this.tableSlots = null;
            this.tableMask = 0;
        } else {
            this.minId = 0;
            this.slotByOffset = null;
            int cap = 1;
            while (cap < count * 2) cap <<= 1;
            this.tableKeys = new Property<?>[cap];
            this.tableSlots = new int[cap];
            Arrays.fill(this.tableSlots, -1);
            this.tableMask = cap - 1;
            for (int i = 0; i < count; i++) {
                Property<?> p = props[i];
                int idx = (((PropertyIdAccess) p).nephritis$propId() * 0x9E3779B9) & tableMask;
                while (tableKeys[idx] != null) idx = (idx + 1) & tableMask;
                tableKeys[idx] = p;
                tableSlots[idx] = i;
            }
        }
    }

    public static FastStatePropertyLayout forOwner(Object owner, Map<Property<?>, Comparable<?>> values) {
        if (values == null || values.isEmpty()) return EMPTY;
        if (owner == null) return buildFrom(values);
        FastStatePropertyLayout cached = BY_OWNER.get(owner);
        if (cached != null && cached.count == values.size()) return cached;
        FastStatePropertyLayout built = buildFrom(values);
        FastStatePropertyLayout prev = BY_OWNER.putIfAbsent(owner, built);
        return (prev != null && prev.count == values.size()) ? prev : built;
    }

    private static FastStatePropertyLayout buildFrom(Map<Property<?>, Comparable<?>> values) {
        Property<?>[] arr = new Property<?>[values.size()];
        int i = 0;
        for (Property<?> p : values.keySet()) arr[i++] = p;
        return new FastStatePropertyLayout(arr);
    }

    public int count() {
        return count;
    }

    public Property<?> propAt(int slot) {
        return props[slot];
    }

    public Object[] extractValues(Map<Property<?>, Comparable<?>> values) {
        if (count == 0) return null;
        Object[] out = new Object[count];
        for (Map.Entry<Property<?>, Comparable<?>> e : values.entrySet()) {
            int s = slot(e.getKey());
            if (s < 0) return null;
            out[s] = e.getValue();
        }
        return out;
    }

    public int slot(Property<?> prop) {
        if (count == 0 || prop == null) return -1;
        int id = ((PropertyIdAccess) prop).nephritis$propId();
        byte[] direct = this.slotByOffset;
        if (direct != null) {
            int off = id - this.minId;
            if (off >= 0 && off < direct.length) {
                return direct[off];
            }
            return -1;
        }
        int idx = (id * 0x9E3779B9) & tableMask;
        while (true) {
            Property<?> k = tableKeys[idx];
            if (k == prop) return tableSlots[idx];
            if (k == null) return -1;
            idx = (idx + 1) & tableMask;
        }
    }

    public int valueIndex(int slot, Comparable<?> val) {
        if (val == null) return -1;
        switch (propKind[slot]) {
            case KIND_BOOL -> {
                if (val instanceof Boolean b) return b ? 1 : 0;
            }
            case KIND_INT -> {
                if (val instanceof Integer iv) {
                    int idx = iv - propMinOrLen[slot];
                    if (idx >= 0 && iv <= propMax[slot]) return idx;
                }
            }
            case KIND_ENUM -> {
                if (val instanceof Enum<?> ev) {
                    int ord = ev.ordinal();
                    if (ord >= 0 && ord < propMinOrLen[slot]) return ord;
                }
            }
            default -> {}
        }
        return -1;
    }

    public int valueTableSize(int slot) {
        return switch (propKind[slot]) {
            case KIND_BOOL -> 2;
            case KIND_INT -> propMax[slot] - propMinOrLen[slot] + 1;
            case KIND_ENUM -> propMinOrLen[slot];
            default -> 0;
        };
    }
}
