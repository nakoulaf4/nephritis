package me.nakoulaf4.nephritis.soa;

import me.nakoulaf4.nephritis.nativebridge.NativeBridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class EntitySoALayout {
    public static final int GRID_MAGIC = 0x4E50_534F;
    public static final int GRID_HEADER_BYTES = 64;
    public static final int HOT_RECORD_BYTES = 80;
    public static final int MAX_ENTITIES = 65_536;

    // Entity capability tiers
    public static final int TIER_0_FULL = 0;
    public static final int TIER_1_PARTIAL = 1;
    public static final int TIER_2_SHADOW = 2;

    // Hot flags bits (must match rust/nephritis_native/src/soa.rs)
    public static final int FLAG_ALIVE = 1 << 0;
    public static final int FLAG_PUSHABLE = 1 << 1;
    public static final int FLAG_COLLIDABLE = 1 << 2;
    public static final int FLAG_ON_GROUND = 1 << 3;
    public static final int FLAG_NO_PHYSICS = 1 << 4;
    public static final int FLAG_VEHICLE = 1 << 5;
    public static final int FLAG_PASSENGER = 1 << 6;
    public static final int FLAG_IN_FLUID = 1 << 7;
    public static final int FLAG_HAS_TARGET = 1 << 8;
    public static final int FLAG_IS_MOB = 1 << 9;
    public static final int TIER_SHIFT = 10;
    public static final int TIER_MASK = 3 << TIER_SHIFT;
    public static final int FLAG_WAKE_LOCK = 1 << 12;
    public static final int FLAG_MOVING = 1 << 13;

    // Type category bitmask (must match query reqMask/excMask)
    public static final int TYPE_LIVING = 1 << 0;
    public static final int TYPE_MOB = 1 << 1;
    public static final int TYPE_PLAYER = 1 << 2;
    public static final int TYPE_ITEM = 1 << 3;
    public static final int TYPE_PROJECTILE = 1 << 4;
    public static final int TYPE_MODDED = 1 << 5;
    public static final int TYPE_MULTIPART = 1 << 6;
    public static final int TYPE_VEHICLE = 1 << 7;
    public static final int TYPE_MONSTER = 1 << 8;
    public static final int TYPE_ANIMAL = 1 << 9;
    public static final int TYPE_VILLAGER = 1 << 10;

    // Cold dirtyFlags bits (must match rust/nephritis_native/src/soa.rs)
    public static final byte DIRTY_PUSH = 1 << 0;
    public static final byte DIRTY_CRAM = 1 << 1;
    public static final byte DIRTY_NEAREST_PLAYER = 1 << 2;
    public static final byte DIRTY_IDLE_SLEEP = 1 << 3;
    public static final byte DIRTY_FALLBACK_PUSH = 1 << 4;
    public static final byte DIRTY_MIDTICK_MOVED = 1 << 5;

    // Batch control flags
    public static final int BATCH_DO_CRAM = 1 << 0;
    public static final int BATCH_DO_NEAREST = 1 << 1;
    public static final int BATCH_DO_SLEEP = 1 << 2;
    public static final int BATCH_SLEEP_NO_PLAYERS = 1 << 3;
    public static final int BATCH_DO_GRID = 1 << 4;

    private EntitySoALayout() {}

    public static int alignStride(int capacity) {
        int raw = capacity + 64;
        return (raw + 63) & ~63;
    }

    public static int tableSizeFor(int stride) {
        int target = Math.max(4096, stride << 1);
        int p = Integer.highestOneBit(target - 1) << 1;
        return p > 0 ? p : 65_536;
    }

    public static int hotBytes(int stride) {
        return ((stride * HOT_RECORD_BYTES) + 63) & ~63;
    }

    public static int coldBytes(int stride) {
        return ((stride * (7 * 4 + 1)) + 63) & ~63;
    }

    public static int playersBytes(int maxPlayers) {
        return ((maxPlayers * 3 * 8) + 63) & ~63;
    }

    public static int gridBytes(int stride, int tableSize) {
        return GRID_HEADER_BYTES + stride * (9 * 4 + 4 * 4) + tableSize * 4;
    }

    /**
     * Allocates a 64-byte-aligned DirectByteBuffer in native byte order.
     * Uses Rust's JNI GetDirectBufferAddress to align the slice to an exact 64-byte
     * cache-line / AVX-512 boundary when native is available; gracefully slices at 0 otherwise.
     */
    public static ByteBuffer allocateAligned64(int sizeBytes) {
        ByteBuffer raw = ByteBuffer.allocateDirect(sizeBytes + 64);
        long addr = NativeBridge.directBufferAddress(raw);
        int offset = 0;
        if (addr != 0L) {
            int rem = (int) (addr & 63L);
            if (rem != 0) {
                offset = 64 - rem;
            }
        }
        raw.position(offset);
        raw.limit(offset + sizeBytes);
        return raw.slice().order(ByteOrder.nativeOrder());
    }
}
