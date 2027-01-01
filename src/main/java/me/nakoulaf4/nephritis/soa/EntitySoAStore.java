package me.nakoulaf4.nephritis.soa;

import com.google.common.collect.ImmutableList;
import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.EntitySectionCacheAccess;
import me.nakoulaf4.nephritis.entity.NephritisThreadScratch;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLog;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import me.nakoulaf4.nephritis.world.SectionBlockMeta;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * Per-ServerLevel Zero-Copy Structure-of-Arrays (SoA) entity store (Step 1, Step 3, Phases 1-4, Step 5).
 *
 * Uses a single cache-line-friendly 80-byte sequential off-heap Hot snapshot stream written by Java
 * (eliminating 17-way L1 set-associativity conflict misses) while Rust builds Morton-sorted SoA planes
 * inside the 64-byte-aligned off-heap Grid slab and writes results into the off-heap Cold SoA slab.
 */
public final class EntitySoAStore {
    private static final int INITIAL_CAPACITY = 512;
    private static final int INITIAL_MAX_PLAYERS = 64;
    private static final float CELL_SIZE = 2.0f;
    private static final float MOVE_PAD = 0.55f;
    private static final float SLEEP_DIST_SQ = 32.0f * 32.0f;
    private static final double MIN_CONTACT = 0.01D;
    private static final double PUSH_SCALE = 0.05D;
    private static final double VANILLA_PAIR_FACTOR = 2.0D;
    private static final double VERIFY_TOLERANCE = 1.0E-5D;
    private static final ImmutableList<Entity> EMPTY_PASSENGERS = ImmutableList.of();
    private static final boolean HAS_SECTION_META =
        PathTypeFastAccess.SectionPathMetaAccess.class.isAssignableFrom(LevelChunkSection.class);

    // HotRecord field byte offsets (must match rust/nephritis_native/src/soa.rs)
    private static final int REC_BYTES = EntitySoALayout.HOT_RECORD_BYTES;
    private static final int OFF_X = 0;
    private static final int OFF_Y = 8;
    private static final int OFF_Z = 16;
    private static final int OFF_HALF_W = 24;
    private static final int OFF_BOX_MIN_Y = 32;
    private static final int OFF_BOX_MAX_Y = 40;
    private static final int OFF_MIN_X = 48;
    private static final int OFF_MAX_X = 52;
    private static final int OFF_MIN_Z = 56;
    private static final int OFF_MAX_Z = 60;
    private static final int OFF_FLAGS = 64;
    private static final int OFF_TYPE_MASK = 68;
    private static final int OFF_ROOT_ID = 72;

    private final ServerLevel level;
    private final boolean pacePush;

    private int capacity;
    private int stride;
    private int tableSize;
    private int count;

    // Dense entity & capability references [0..count)
    private Entity[] entities;
    private EntityCapabilities[] caps;
    private int[] wakeTicks;
    // Per-slot 16x16x16 section no-climbable cache keyed by per-section writeVersion (immune to unrelated chunk edits!)
    private PathTypeFastAccess.SectionPathMetaAccess[] climbSecMeta;
    private long[] climbSectionKey;
    private int[] climbSecVer;

    // Off-heap 64-byte-aligned DirectByteBuffers (Zero-Copy JNI)
    private ByteBuffer hotBuf;
    private ByteBuffer coldBuf;
    private ByteBuffer gridBuf;
    private ByteBuffer hitsBuf;
    private ByteBuffer playersBuf;
    private long gridAddr;
    private int gridCapBytes;
    private long hitsAddr;
    private boolean usePtrQuery;
    private int maxPlayers;

    // Typed views into coldBuf (SoA outputs)
    private FloatBuffer followRangeSqBuf, nearestPlayerDistSqBuf, pushOutXBuf, pushOutZBuf;
    private IntBuffer nearestPlayerIdxBuf, crammingCountBuf, neighborCountBuf;
    private ByteBuffer dirtyFlagsBuf;

    // Typed views into playersBuf & hitsBuf
    private DoubleBuffer playerXBuf, playerYBuf, playerZBuf;
    private IntBuffer hitsIntBuf;

    // Active players, collidable entities & multipart sub-parts snapshot for current tick
    private ServerPlayer[] activePlayers = new ServerPlayer[INITIAL_MAX_PLAYERS];
    private int activePlayerCount;
    private Entity[] tickParts = EntitySoAAdapter.EMPTY_PARTS;
    private Entity[] collidableParts = EntitySoAAdapter.EMPTY_PARTS;
    private int collidablePartsCount;
    private double partsMinX = Double.POSITIVE_INFINITY;
    private double partsMinY = Double.POSITIVE_INFINITY;
    private double partsMinZ = Double.POSITIVE_INFINITY;
    private double partsMaxX = Double.NEGATIVE_INFINITY;
    private double partsMaxY = Double.NEGATIVE_INFINITY;
    private double partsMaxZ = Double.NEGATIVE_INFINITY;
    private Entity[] collidableEntities = new Entity[32];
    private int collidableCount;
    private int worldTypeMask;

    // Mid-tick mutation buffers (keep soaId & gridBuf immutable during batchActive)
    private int[] midTickDirty = new int[256];
    private int midTickDirtyCount;
    private double dirtyMinX = Double.POSITIVE_INFINITY;
    private double dirtyMinY = Double.POSITIVE_INFINITY;
    private double dirtyMinZ = Double.POSITIVE_INFINITY;
    private double dirtyMaxX = Double.NEGATIVE_INFINITY;
    private double dirtyMaxY = Double.NEGATIVE_INFINITY;
    private double dirtyMaxZ = Double.NEGATIVE_INFINITY;
    private boolean needsStaleCompact;
    private Entity[] midTickAdded = new Entity[64];
    private int midTickAddedCount;
    private int[] pendingRemovals = new int[256];
    private int pendingRemovalCount;

    // O(1) query deduplication stamp
    private int[] queryStamp;
    private int currentQueryStamp;

    // Per-tick state
    private boolean batchActive;
    private boolean gridBuilt;
    private boolean capacityOverflow;
    private int queriesThisTick;
    private int gridWantedTicks;
    private boolean nativeBatchUsed;
    private boolean anySleepingThisTick;
    private int lastBatchTick = Integer.MIN_VALUE;
    private int cachedMaxCramming = 24;
    private int tier0Count, tier1Count, tier2Count;
    private long lastChangeLogHead;
    private boolean blocksChangedThisTick;
    private int tickCounter;

    // Java fallback spatial scratch (only allocated if native SoA is unavailable)
    private int[] fbCellsHead;
    private int[] fbCellsNext;
    private long[] fbCellsKey;
    private int fbTableMask;

    // Diagnostics
    private long totalBatches;
    private long totalNativeBatches;
    private long totalJavaBatches;
    private long totalBatchNanos;
    private long totalPushed;
    private long totalCrammed;
    private long totalFallbacks;
    private long totalQueries;
    private long totalQueryHits;
    private long totalNearestHits;
    private long totalSleepSkips;
    private long totalVerifyChecks;
    private long totalVerifyMismatches;
    private long totalPushFastHits;
    private long totalPushFallbackMisses;

    public EntitySoAStore(ServerLevel level) {
        this.level = level;
        this.pacePush = NephritisMixinPlugin.network().pacePushedMobs();
        allocateStorage(INITIAL_CAPACITY);
        allocatePlayers(INITIAL_MAX_PLAYERS);
        if (level instanceof ChangeLogHolder holder) {
            this.lastChangeLogHead = holder.nephritis$pathChangeLog().head();
        }
    }

    private void allocateStorage(int newCap) {
        int clamped = Math.min(EntitySoALayout.MAX_ENTITIES, Math.max(INITIAL_CAPACITY, newCap));
        int newStride = EntitySoALayout.alignStride(clamped);
        int newTable = EntitySoALayout.tableSizeFor(newStride);

        ByteBuffer newHot = EntitySoALayout.allocateAligned64(EntitySoALayout.hotBytes(newStride));
        ByteBuffer newCold = EntitySoALayout.allocateAligned64(EntitySoALayout.coldBytes(newStride));
        ByteBuffer newGrid = EntitySoALayout.allocateAligned64(EntitySoALayout.gridBytes(newStride, newTable));
        ByteBuffer newHits = EntitySoALayout.allocateAligned64(newStride * 4);

        Entity[] newEnts = new Entity[clamped];
        EntityCapabilities[] newCaps = new EntityCapabilities[clamped];
        int[] newWake = new int[clamped];
        Arrays.fill(newWake, -1);
        PathTypeFastAccess.SectionPathMetaAccess[] newClimbMeta = new PathTypeFastAccess.SectionPathMetaAccess[clamped];
        long[] newClimbKey = new long[clamped];
        int[] newClimbVer = new int[clamped];
        int[] newStamp = new int[clamped];

        int s4 = newStride * 4;
        FloatBuffer nFollowSq = sliceFloat(newCold, 0, newStride);
        FloatBuffer nNearDist = sliceFloat(newCold, s4, newStride);
        FloatBuffer nPushX = sliceFloat(newCold, 2 * s4, newStride);
        FloatBuffer nPushZ = sliceFloat(newCold, 3 * s4, newStride);
        IntBuffer nNearIdx = sliceInt(newCold, 4 * s4, newStride);
        IntBuffer nCram = sliceInt(newCold, 5 * s4, newStride);
        IntBuffer nNeigh = sliceInt(newCold, 6 * s4, newStride);
        ByteBuffer nDirty = sliceBytes(newCold, 7 * s4, newStride);

        if (this.entities != null && this.count > 0) {
            int n = this.count;
            System.arraycopy(this.entities, 0, newEnts, 0, n);
            System.arraycopy(this.caps, 0, newCaps, 0, n);
            System.arraycopy(this.wakeTicks, 0, newWake, 0, n);
            System.arraycopy(this.climbSecMeta, 0, newClimbMeta, 0, n);
            System.arraycopy(this.climbSectionKey, 0, newClimbKey, 0, n);
            System.arraycopy(this.climbSecVer, 0, newClimbVer, 0, n);
            for (int i = 0; i < n; i++) {
                nFollowSq.put(i, this.followRangeSqBuf.get(i));
            }
        }

        this.capacity = clamped;
        this.stride = newStride;
        this.tableSize = newTable;
        this.entities = newEnts;
        this.caps = newCaps;
        this.wakeTicks = newWake;
        this.climbSecMeta = newClimbMeta;
        this.climbSectionKey = newClimbKey;
        this.climbSecVer = newClimbVer;
        this.queryStamp = newStamp;
        this.currentQueryStamp = 0;

        this.hotBuf = newHot;
        this.coldBuf = newCold;
        this.gridBuf = newGrid;
        this.hitsBuf = newHits;
        this.hitsIntBuf = newHits.asIntBuffer();
        this.gridCapBytes = newGrid.capacity();
        this.gridAddr = NativeBridge.directBufferAddress(newGrid);
        this.hitsAddr = NativeBridge.directBufferAddress(newHits);
        this.usePtrQuery = this.gridAddr != 0L && this.hitsAddr != 0L;

        this.followRangeSqBuf = nFollowSq;
        this.nearestPlayerDistSqBuf = nNearDist;
        this.pushOutXBuf = nPushX;
        this.pushOutZBuf = nPushZ;
        this.nearestPlayerIdxBuf = nNearIdx;
        this.crammingCountBuf = nCram;
        this.neighborCountBuf = nNeigh;
        this.dirtyFlagsBuf = nDirty;
    }

    private void allocatePlayers(int newMax) {
        int cap = Math.max(INITIAL_MAX_PLAYERS, newMax);
        ByteBuffer buf = EntitySoALayout.allocateAligned64(EntitySoALayout.playersBytes(cap));
        this.playersBuf = buf;
        this.maxPlayers = cap;
        this.playerXBuf = sliceDoubleAtByte(buf, 0, cap);
        this.playerYBuf = sliceDoubleAtByte(buf, cap * 8, cap);
        this.playerZBuf = sliceDoubleAtByte(buf, cap * 16, cap);
        if (this.activePlayers.length < cap) {
            this.activePlayers = new ServerPlayer[cap];
        }
    }

    private static DoubleBuffer sliceDoubleAtByte(ByteBuffer base, int byteOffset, int len) {
        ByteBuffer dup = base.duplicate().order(base.order());
        dup.position(byteOffset).limit(byteOffset + len * 8);
        return dup.slice().order(base.order()).asDoubleBuffer();
    }

    private static FloatBuffer sliceFloat(ByteBuffer base, int byteOffset, int len) {
        ByteBuffer dup = base.duplicate().order(base.order());
        dup.position(byteOffset).limit(byteOffset + len * 4);
        return dup.slice().order(base.order()).asFloatBuffer();
    }

    private static IntBuffer sliceInt(ByteBuffer base, int byteOffset, int len) {
        ByteBuffer dup = base.duplicate().order(base.order());
        dup.position(byteOffset).limit(byteOffset + len * 4);
        return dup.slice().order(base.order()).asIntBuffer();
    }

    private static ByteBuffer sliceBytes(ByteBuffer base, int byteOffset, int len) {
        ByteBuffer dup = base.duplicate().order(base.order());
        dup.position(byteOffset).limit(byteOffset + len);
        return dup.slice().order(base.order());
    }

    public boolean isBatchActive() {
        return batchActive;
    }

    public boolean isGridBuilt() {
        return gridBuilt;
    }

    public int count() {
        return count;
    }

    public ServerLevel level() {
        return level;
    }

    public void add(Entity entity) {
        if (entity == null || entity.isRemoved()) return;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        if (acc.nephritis$soaStore() == this && acc.nephritis$soaId() >= 0) {
            return;
        }
        if (batchActive) {
            if (midTickAddedCount >= midTickAdded.length) {
                midTickAdded = Arrays.copyOf(midTickAdded, midTickAdded.length << 1);
            }
            midTickAdded[midTickAddedCount++] = entity;
            if (EntityCapabilities.of(entity).isMultipart) {
                refreshPartsSnapshot();
            }
            return;
        }
        addDense(entity);
    }

    private void addDense(Entity entity) {
        if (entity == null || entity.isRemoved() || entity.level() != this.level) return;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        if (acc.nephritis$soaStore() == this && acc.nephritis$soaId() >= 0) {
            return;
        }
        if (count >= EntitySoALayout.MAX_ENTITIES) {
            capacityOverflow = true;
            return;
        }
        if (count >= capacity) {
            allocateStorage(Math.min(EntitySoALayout.MAX_ENTITIES, capacity << 1));
        }
        int id = count++;
        EntityCapabilities cap = EntityCapabilities.of(entity);
        entities[id] = entity;
        caps[id] = cap;
        wakeTicks[id] = -1;
        climbSecMeta[id] = null;
        followRangeSqBuf.put(id, EntitySoAAdapter.followRangeSq(entity));
        acc.nephritis$setSoaStore(this);
        acc.nephritis$setSoaId(id);
    }

    public void remove(Entity entity) {
        if (entity == null) return;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        if (acc.nephritis$soaStore() != this) return;
        int id = acc.nephritis$soaId();
        if (id < 0 || id >= count || entities[id] != entity) {
            acc.nephritis$setSoaId(-1);
            acc.nephritis$setSoaStore(null);
            return;
        }
        acc.nephritis$setSoaId(-1);
        acc.nephritis$setSoaStore(null);
        if (batchActive) {
            entities[id] = null;
            if (pendingRemovalCount >= pendingRemovals.length) {
                pendingRemovals = Arrays.copyOf(pendingRemovals, pendingRemovals.length << 1);
            }
            pendingRemovals[pendingRemovalCount++] = id;
            return;
        }
        swapRemoveAt(id);
    }

    private void swapRemoveAt(int id) {
        int last = --count;
        if (id < last) {
            Entity moved = entities[last];
            entities[id] = moved;
            caps[id] = caps[last];
            wakeTicks[id] = wakeTicks[last];
            climbSecMeta[id] = climbSecMeta[last];
            climbSectionKey[id] = climbSectionKey[last];
            climbSecVer[id] = climbSecVer[last];
            followRangeSqBuf.put(id, followRangeSqBuf.get(last));
            if (moved != null) {
                ((EntitySoAAccess) moved).nephritis$setSoaId(id);
            }
        }
        entities[last] = null;
        caps[last] = null;
        wakeTicks[last] = -1;
        climbSecMeta[last] = null;
    }

    private void flushPendingMutations() {
        if (pendingRemovalCount > 0) {
            for (int k = 0; k < pendingRemovalCount; k++) {
                int id = pendingRemovals[k];
                if (id < count && entities[id] == null) {
                    while (count > id && entities[count - 1] == null) {
                        count--;
                        caps[count] = null;
                    }
                    if (id < count) {
                        swapRemoveAt(id);
                    }
                }
            }
            pendingRemovalCount = 0;
        }
        if (midTickAddedCount > 0) {
            for (int k = 0; k < midTickAddedCount; k++) {
                Entity e = midTickAdded[k];
                midTickAdded[k] = null;
                addDense(e);
            }
            midTickAddedCount = 0;
        }
        midTickDirtyCount = 0;
        dirtyMinX = Double.POSITIVE_INFINITY;
        dirtyMinY = Double.POSITIVE_INFINITY;
        dirtyMinZ = Double.POSITIVE_INFINITY;
        dirtyMaxX = Double.NEGATIVE_INFINITY;
        dirtyMaxY = Double.NEGATIVE_INFINITY;
        dirtyMaxZ = Double.NEGATIVE_INFINITY;
    }

    /**
     * Called from EntitySoAMixin on Entity.setBoundingBox(AABB) TAIL.
     * Reads all 6 pre-tick bounds from a single 80-byte HotRecord cache line!
     */
    public void onBoundsChanged(int soaId, AABB box) {
        if (!gridBuilt || !batchActive || soaId < 0 || soaId >= count || box == null) return;
        byte dirty = dirtyFlagsBuf.get(soaId);
        if ((dirty & EntitySoALayout.DIRTY_MIDTICK_MOVED) != 0) {
            expandDirtyEnvelope(box);
            return;
        }

        final ByteBuffer hot = this.hotBuf;
        final int off = soaId * REC_BYTES;
        if ((float) box.minX < hot.getFloat(off + OFF_MIN_X) - MOVE_PAD
            || (float) box.maxX > hot.getFloat(off + OFF_MAX_X) + MOVE_PAD
            || (float) box.minZ < hot.getFloat(off + OFF_MIN_Z) - MOVE_PAD
            || (float) box.maxZ > hot.getFloat(off + OFF_MAX_Z) + MOVE_PAD
            || box.minY < hot.getDouble(off + OFF_BOX_MIN_Y) - MOVE_PAD
            || box.maxY > hot.getDouble(off + OFF_BOX_MAX_Y) + MOVE_PAD) {
            markMidTickMoved(soaId, box, dirty);
        }
    }

    private void markMidTickMoved(int soaId, AABB box, byte dirty) {
        dirtyFlagsBuf.put(soaId, (byte) (dirty | EntitySoALayout.DIRTY_MIDTICK_MOVED));
        if (midTickDirtyCount >= midTickDirty.length) {
            midTickDirty = Arrays.copyOf(midTickDirty, midTickDirty.length << 1);
        }
        midTickDirty[midTickDirtyCount++] = soaId;
        expandDirtyEnvelope(box);
    }

    private void expandDirtyEnvelope(AABB box) {
        if (box.minX < dirtyMinX) dirtyMinX = box.minX;
        if (box.minY < dirtyMinY) dirtyMinY = box.minY;
        if (box.minZ < dirtyMinZ) dirtyMinZ = box.minZ;
        if (box.maxX > dirtyMaxX) dirtyMaxX = box.maxX;
        if (box.maxY > dirtyMaxY) dirtyMaxY = box.maxY;
        if (box.maxZ > dirtyMaxZ) dirtyMaxZ = box.maxZ;
    }

    /**
     * Step 3: Single sequential Pre-Tick Snapshot -> Single Zero-Copy Rust SIMD Batch Call.
     * Kept modular so snapshotHotRecords stays a small counted loop that C2 compiles at Tier 4
     * without uncommon-trap deopts.
     */
    public void preTick(int serverTick) {
        flushPendingMutations();
        batchActive = false;
        gridBuilt = false;
        nativeBatchUsed = false;

        if (!EntitySoAManager.isEnabled() || !EntitySoAAdapter.levelRunsNormally(level)) {
            return;
        }
        final int n = this.count;
        if (n < EntitySoAManager.breakEvenThreshold()) {
            return;
        }

        if (queriesThisTick >= 16) {
            gridWantedTicks = 40;
        }
        queriesThisTick = 0;
        final boolean wantGrid = EntitySoAManager.isPhase2Query()
            && (gridWantedTicks > 0 || EntitySoAManager.isVerifyMode());
        if (gridWantedTicks > 0) {
            gridWantedTicks--;
        }

        final long startNs = System.nanoTime();
        lastBatchTick = serverTick;
        tickCounter++;
        cachedMaxCramming = EntitySoAAdapter.maxEntityCramming(level);
        refreshPartsSnapshot();

        if (level instanceof ChangeLogHolder holder) {
            long head = holder.nephritis$pathChangeLog().head();
            blocksChangedThisTick = (head != lastChangeLogHead);
            lastChangeLogHead = head;
        } else {
            blocksChangedThisTick = false;
        }

        final int pCount = packPlayers();
        final boolean wantSleep = EntitySoAManager.isPhase4AdaptiveSleep()
            && !(DynamicAiThrottle.isEnabled() && pCount == 0);
        this.needsStaleCompact = snapshotCoreRecords(n);
        if (wantSleep && this.tier0Count > 0) {
            snapshotTier0SleepFlags(serverTick, n);
        }
        dispatchBatch(n, pCount, wantSleep, wantGrid);

        totalBatches++;
        totalBatchNanos += Math.max(0L, System.nanoTime() - startNs);

        if (EntitySoAManager.isVerifyMode() && (tickCounter % EntitySoAManager.verifyInterval()) == 0) {
            verifySampledCramming();
        }
    }

    private boolean resolveSectionNoClimbable(ServerLevel lvl, int slot, int sx, int by, int sz, long secKey) {
        LevelChunk chunk = NephritisThreadScratch.get().getTickChunk(lvl, sx, sz);
        if (chunk == null) {
            this.climbSecMeta[slot] = null;
            return false;
        }
        int secIdx = lvl.getSectionIndex(by);
        LevelChunkSection[] secs = chunk.getSections();
        if (secIdx < 0 || secIdx >= secs.length) {
            this.climbSecMeta[slot] = null;
            return false;
        }
        LevelChunkSection sec = secs[secIdx];
        if (sec == null) {
            this.climbSecMeta[slot] = null;
            return false;
        }
        PathTypeFastAccess.SectionPathMetaAccess meta = (PathTypeFastAccess.SectionPathMetaAccess) sec;
        int ver = meta.nephritis$getWriteVersion();
        int flags = SectionBlockMeta.computeHomeFlags(sec);
        if ((flags & EntitySectionCacheAccess.FLAG_NO_CLIMBABLE) != 0) {
            this.climbSecMeta[slot] = meta;
            this.climbSectionKey[slot] = secKey;
            this.climbSecVer[slot] = ver;
            return true;
        }
        this.climbSecMeta[slot] = null;
        return false;
    }

    private void refreshPartsSnapshot() {
        Entity[] parts = EntitySoAAdapter.snapshotParts(level);
        this.tickParts = parts;
        int len = parts.length;
        if (len == 0) {
            this.collidableParts = EntitySoAAdapter.EMPTY_PARTS;
            this.collidablePartsCount = 0;
            this.partsMinX = Double.POSITIVE_INFINITY;
            this.partsMinY = Double.POSITIVE_INFINITY;
            this.partsMinZ = Double.POSITIVE_INFINITY;
            this.partsMaxX = Double.NEGATIVE_INFINITY;
            this.partsMaxY = Double.NEGATIVE_INFINITY;
            this.partsMaxZ = Double.NEGATIVE_INFINITY;
            return;
        }
        double mnX = Double.POSITIVE_INFINITY, mnY = Double.POSITIVE_INFINITY, mnZ = Double.POSITIVE_INFINITY;
        double mxX = Double.NEGATIVE_INFINITY, mxY = Double.NEGATIVE_INFINITY, mxZ = Double.NEGATIVE_INFINITY;
        Entity[] col = this.collidableParts.length < len ? new Entity[len] : this.collidableParts;
        int colCnt = 0;
        for (int i = 0; i < len; i++) {
            Entity p = parts[i];
            if (p == null || p.isRemoved()) continue;
            AABB pb = p.getBoundingBox();
            if (pb.minX < mnX) mnX = pb.minX;
            if (pb.minY < mnY) mnY = pb.minY;
            if (pb.minZ < mnZ) mnZ = pb.minZ;
            if (pb.maxX > mxX) mxX = pb.maxX;
            if (pb.maxY > mxY) mxY = pb.maxY;
            if (pb.maxZ > mxZ) mxZ = pb.maxZ;
            EntityCapabilities pc = EntityCapabilities.of(p);
            if (pc.isCollidableCandidate && (EntitySoAAdapter.canBeCollidedWith(p) || !pc.isVanilla)) {
                col[colCnt++] = p;
            }
        }
        // Pad partsBounds by 4.0 blocks so rotating/stepping multipart boss arms stay enclosed all tick!
        final double partPad = 4.0D;
        this.collidableParts = col;
        this.collidablePartsCount = colCnt;
        this.partsMinX = mnX - partPad;
        this.partsMinY = mnY - partPad;
        this.partsMinZ = mnZ - partPad;
        this.partsMaxX = mxX + partPad;
        this.partsMaxY = mxY + partPad;
        this.partsMaxZ = mxZ + partPad;
    }

    private boolean snapshotCoreRecords(int n) {
        final Entity[] ents = this.entities;
        final EntityCapabilities[] capArr = this.caps;
        final PathTypeFastAccess.SectionPathMetaAccess[] cMetaArr = this.climbSecMeta;
        final long[] cKeyArr = this.climbSectionKey;
        final int[] cVerArr = this.climbSecVer;
        final ByteBuffer hot = this.hotBuf;
        final ServerLevel lvl = this.level;
        Entity[] colArr = this.collidableEntities;
        int colCnt = 0;
        int wTypeMask = 0;
        int t0 = 0, t1 = 0, t2 = 0;
        int pFast = 0, pMiss = 0;
        boolean stale = false;
        int off = 0;

        for (int i = 0; i < n; i++, off += REC_BYTES) {
            Entity e = ents[i];
            if (e == null || e.isRemoved() || e.level() != lvl) {
                hot.putInt(off + OFF_FLAGS, 0);
                hot.putInt(off + OFF_TYPE_MASK, 0);
                stale = true;
                continue;
            }
            EntityCapabilities cap = capArr[i];
            int tier = cap.tier();
            if (tier == EntitySoALayout.TIER_0_FULL) t0++;
            else if (tier == EntitySoALayout.TIER_1_PARTIAL) t1++;
            else t2++;

            wTypeMask |= cap.typeMask;
            Vec3 pos = e.position();
            AABB box = e.getBoundingBox();

            hot.putDouble(off + OFF_X, pos.x);
            hot.putDouble(off + OFF_Y, pos.y);
            hot.putDouble(off + OFF_Z, pos.z);
            hot.putDouble(off + OFF_HALF_W, (box.maxX - box.minX) * 0.5D);
            hot.putDouble(off + OFF_BOX_MIN_Y, box.minY);
            hot.putDouble(off + OFF_BOX_MAX_Y, box.maxY);
            hot.putFloat(off + OFF_MIN_X, (float) box.minX);
            hot.putFloat(off + OFF_MAX_X, (float) box.maxX);
            hot.putFloat(off + OFF_MIN_Z, (float) box.minZ);
            hot.putFloat(off + OFF_MAX_Z, (float) box.maxZ);

            int flags = tier << EntitySoALayout.TIER_SHIFT;
            boolean alive = !cap.isLiving || ((LivingEntity) e).isAlive();
            if (alive) flags |= EntitySoALayout.FLAG_ALIVE;
            if (e.onGround()) flags |= EntitySoALayout.FLAG_ON_GROUND;
            if (e.noPhysics) flags |= EntitySoALayout.FLAG_NO_PHYSICS;
            List<Entity> pass = e.getPassengers();
            if (pass != EMPTY_PASSENGERS && !pass.isEmpty()) flags |= EntitySoALayout.FLAG_VEHICLE;
            boolean passenger = e.isPassenger();
            if (passenger) flags |= EntitySoALayout.FLAG_PASSENGER;
            if (cap.isMob) flags |= EntitySoALayout.FLAG_IS_MOB;
            if (cap.isCollidableCandidate
                && (cap.isVehicle || cap.isShulker || EntitySoAAdapter.canBeCollidedWith(e) || !cap.isVanilla)) {
                flags |= EntitySoALayout.FLAG_COLLIDABLE;
                if (colCnt >= colArr.length) {
                    colArr = Arrays.copyOf(colArr, colArr.length << 1);
                    this.collidableEntities = colArr;
                }
                colArr[colCnt++] = e;
            }
            if ((cap.isLiving || cap.isVehicle) && alive && (!cap.isPlayer || !e.isSpectator())) {
                boolean pushable;
                if (HAS_SECTION_META && !cap.overridesIsPushable && cap.isLiving) {
                    int sx = Mth.floor(pos.x) >> 4;
                    int by = Mth.floor(pos.y);
                    int sz = Mth.floor(pos.z) >> 4;
                    long secKey = SectionPos.asLong(sx, by >> 4, sz);
                    PathTypeFastAccess.SectionPathMetaAccess meta = cMetaArr[i];
                    if (meta != null && cKeyArr[i] == secKey && meta.nephritis$getWriteVersion() == cVerArr[i]) {
                        pushable = true;
                        pFast++;
                    } else if (resolveSectionNoClimbable(lvl, i, sx, by, sz, secKey)) {
                        pushable = true;
                        pFast++;
                    } else {
                        pushable = e.isPushable();
                        pMiss++;
                    }
                } else {
                    pushable = e.isPushable();
                    pMiss++;
                }
                if (pushable) flags |= EntitySoALayout.FLAG_PUSHABLE;
            }
            hot.putInt(off + OFF_FLAGS, flags);
            hot.putInt(off + OFF_TYPE_MASK, cap.typeMask);

            int eid = e.getId();
            hot.putInt(off + OFF_ROOT_ID, passenger ? resolveRootId(e, eid) : eid);
        }
        if (colCnt < this.collidableCount) {
            Arrays.fill(colArr, colCnt, this.collidableCount, null);
        }
        this.collidableCount = colCnt;
        this.worldTypeMask = wTypeMask;
        this.tier0Count = t0;
        this.tier1Count = t1;
        this.tier2Count = t2;
        this.totalPushFastHits += pFast;
        this.totalPushFallbackMisses += pMiss;
        return stale;
    }

    private void snapshotTier0SleepFlags(int serverTick, int n) {
        final Entity[] ents = this.entities;
        final EntityCapabilities[] capArr = this.caps;
        final int[] wakeArr = this.wakeTicks;
        final ByteBuffer hot = this.hotBuf;
        int off = 0;

        for (int i = 0; i < n; i++, off += REC_BYTES) {
            EntityCapabilities cap = capArr[i];
            if (!cap.canAdaptiveSleep()) continue;
            Mob mob = (Mob) ents[i];
            if (mob == null) continue;
            int flags = hot.getInt(off + OFF_FLAGS);
            if ((flags & (EntitySoALayout.FLAG_ALIVE | EntitySoALayout.FLAG_ON_GROUND))
                != (EntitySoALayout.FLAG_ALIVE | EntitySoALayout.FLAG_ON_GROUND)) continue;
            // Fast early-out: chasing mobs (target != null) cannot sleep -> skip fluid interface cast & velocity!
            if (mob.getTarget() != null) {
                hot.putInt(off + OFF_FLAGS, flags | EntitySoALayout.FLAG_HAS_TARGET);
                continue;
            }
            if (mob.tickCount < 20 || mob.hurtTime > 0 || wakeArr[i] >= serverTick
                || EntitySoAAdapter.isLeashedFast(mob)) {
                hot.putInt(off + OFF_FLAGS, flags | EntitySoALayout.FLAG_WAKE_LOCK);
                continue;
            }
            Vec3 vel = mob.getDeltaMovement();
            if (vel.x * vel.x + vel.z * vel.z >= 1.0e-6D || vel.y > 0.01D || vel.y < -0.15D) {
                hot.putInt(off + OFF_FLAGS, flags | EntitySoALayout.FLAG_MOVING);
                continue;
            }
            if (mob.isInWater() || mob.isInLava()) {
                hot.putInt(off + OFF_FLAGS, flags | EntitySoALayout.FLAG_IN_FLUID);
            }
        }
    }

    private static int resolveRootId(Entity e, int fallbackId) {
        Entity root = e.getRootVehicle();
        return root != null ? EntitySoAAdapter.entityId(root) : fallbackId;
    }

    private int packPlayers() {
        List<ServerPlayer> players = level.players();
        int pRaw = players.size();
        if (pRaw == 0) {
            this.activePlayerCount = 0;
            return 0;
        }
        if (pRaw > maxPlayers) {
            allocatePlayers(Math.max(pRaw, maxPlayers << 1));
        }
        int pCount = 0;
        for (int p = 0; p < pRaw; p++) {
            ServerPlayer sp = players.get(p);
            if (sp == null || sp.isRemoved() || sp.isSpectator()) continue;
            activePlayers[pCount] = sp;
            Vec3 pp = EntitySoAAdapter.position(sp);
            playerXBuf.put(pCount, pp.x);
            playerYBuf.put(pCount, pp.y);
            playerZBuf.put(pCount, pp.z);
            pCount++;
        }
        this.activePlayerCount = pCount;
        return pCount;
    }

    private void dispatchBatch(int n, int pCount, boolean wantSleep, boolean wantGrid) {
        int batchFlags = 0;
        if (wantGrid) batchFlags |= EntitySoALayout.BATCH_DO_GRID;
        if (EntitySoAManager.isPhase1Cramming()) batchFlags |= EntitySoALayout.BATCH_DO_CRAM;
        if (EntitySoAManager.isPhase3NearestPlayer()) batchFlags |= EntitySoALayout.BATCH_DO_NEAREST;
        if (wantSleep) {
            batchFlags |= EntitySoALayout.BATCH_DO_SLEEP;
            if (EntitySoAManager.isSleepWhenNoPlayers()) {
                batchFlags |= EntitySoALayout.BATCH_SLEEP_NO_PLAYERS;
            }
        }

        if (NativeBridge.isSoaAvailable()) {
            int rc = NativeBridge.soaTickBatch(
                hotBuf, coldBuf, gridBuf, playersBuf,
                n, pCount, stride, tableSize, maxPlayers,
                CELL_SIZE, MOVE_PAD, SLEEP_DIST_SQ, batchFlags
            );
            if (rc == 0) {
                nativeBatchUsed = true;
                batchActive = true;
                gridBuilt = wantGrid;
                totalNativeBatches++;
                setAnySleeping(wantSleep && gridBuf.getInt(12 * 4) > 0);
                return;
            }
        }
        boolean fbSleeping = runJavaFallbackBatch(n, pCount, batchFlags);
        batchActive = true;
        gridBuilt = wantGrid;
        totalJavaBatches++;
        setAnySleeping(wantSleep && fbSleeping);
    }

    private void setAnySleeping(boolean sleeping) {
        if (sleeping != this.anySleepingThisTick) {
            this.anySleepingThisTick = sleeping;
            EntitySoAManager.adjustSleepingStores(sleeping ? 1 : -1);
        }
    }

    private void compactStaleEntities() {
        int i = 0;
        while (i < count) {
            Entity e = entities[i];
            if (e == null || e.isRemoved() || e.level() != this.level) {
                if (e != null) {
                    EntitySoAAccess acc = (EntitySoAAccess) e;
                    if (acc.nephritis$soaStore() == this) {
                        acc.nephritis$setSoaId(-1);
                        acc.nephritis$setSoaStore(null);
                    }
                }
                swapRemoveAt(i);
                continue;
            }
            i++;
        }
    }

    public void postTick() {
        if (batchActive && EntitySoAManager.isVerifyMode() && (tickCounter % EntitySoAManager.verifyInterval()) == 0) {
            verifyAabbDrift();
        }
        setAnySleeping(false);
        batchActive = false;
        gridBuilt = false;
        flushPendingMutations();
        if (needsStaleCompact) {
            needsStaleCompact = false;
            compactStaleEntities();
        }
    }

    // =========================================================================
    // Phase 1: Lazy O(1) Push & Cramming Apply inside LivingEntity.pushEntities
    // =========================================================================

    public boolean handlePushEntities(Mob mob) {
        if (!batchActive || !EntitySoAManager.isPhase1Cramming()) return false;
        EntitySoAAccess acc = (EntitySoAAccess) mob;
        if (acc.nephritis$soaStore() != this) return false;
        int id = acc.nephritis$soaId();
        if (id < 0 || id >= count || entities[id] != mob) return false;
        EntityCapabilities cap = caps[id];
        if (cap == null || !cap.canFastPush()) return false;

        try {
            byte dirty = dirtyFlagsBuf.get(id);
            if ((dirty & EntitySoALayout.DIRTY_FALLBACK_PUSH) != 0) {
                totalFallbacks++;
                return false;
            }
            if ((dirty & EntitySoALayout.DIRTY_PUSH) != 0) {
                float px = pushOutXBuf.get(id);
                float pz = pushOutZBuf.get(id);
                if (Float.isFinite(px) && Float.isFinite(pz) && (px != 0.0f || pz != 0.0f)) {
                    EntitySoAAdapter.applyPacedPush(mob, px, pz, pacePush);
                    totalPushed++;
                }
            }
            if ((dirty & EntitySoALayout.DIRTY_CRAM) != 0) {
                int cram = crammingCountBuf.get(id);
                if (cachedMaxCramming > 0 && cram > cachedMaxCramming - 1 && mob.getRandom().nextInt(4) == 0) {
                    EntitySoAAdapter.hurtCramming(mob, level);
                    totalCrammed++;
                }
            }
            if ((dirty & (EntitySoALayout.DIRTY_PUSH | EntitySoALayout.DIRTY_CRAM)) != 0) {
                dirtyFlagsBuf.put(id, (byte) (dirty & ~(EntitySoALayout.DIRTY_PUSH | EntitySoALayout.DIRTY_CRAM)));
            }
            return true;
        } catch (Throwable t) {
            cap.downgrade("Exception during SoA pushEntities apply: " + t.getClass().getSimpleName());
            return false;
        }
    }

    // =========================================================================
    // Phase 2A: O(1) Collidable Entity Fast-Path (works WITH multipart bosses!)
    // =========================================================================

    public List<VoxelShape> collectEntityCollisions(Entity source, AABB bounds) {
        if (!batchActive || capacityOverflow || !EntitySoAManager.isPhase2Query() || bounds == null) return null;
        if (bounds.getSize() < 1.0E-7D) return List.of();
        int colCnt = this.collidableCount;
        int colParts = this.collidablePartsCount;
        int addedCnt = this.midTickAddedCount;
        if (colCnt == 0 && colParts == 0 && addedCnt == 0) {
            return List.of();
        }
        if (colCnt > 128) return null;
        double qMinX = bounds.minX - 1.0E-7D;
        double qMinY = bounds.minY - 1.0E-7D;
        double qMinZ = bounds.minZ - 1.0E-7D;
        double qMaxX = bounds.maxX + 1.0E-7D;
        double qMaxY = bounds.maxY + 1.0E-7D;
        double qMaxZ = bounds.maxZ + 1.0E-7D;
        ArrayList<VoxelShape> shapes = null;
        final Entity[] cols = this.collidableEntities;
        for (int i = 0; i < colCnt; i++) {
            Entity e = cols[i];
            if (e == null || e == source || e.isRemoved() || e.isSpectator()) continue;
            AABB eb = e.getBoundingBox();
            if (eb.minX >= qMaxX || eb.maxX <= qMinX
                || eb.minY >= qMaxY || eb.maxY <= qMinY
                || eb.minZ >= qMaxZ || eb.maxZ <= qMinZ) continue;
            if (source != null ? !source.canCollideWith(e) : !EntitySoAAdapter.canBeCollidedWith(e)) continue;
            if (shapes == null) shapes = new ArrayList<>(4);
            shapes.add(Shapes.create(eb));
        }
        if (colParts > 0 && qMaxX > partsMinX && qMinX < partsMaxX
            && qMaxY > partsMinY && qMinY < partsMaxY
            && qMaxZ > partsMinZ && qMinZ < partsMaxZ) {
            final Entity[] cp = this.collidableParts;
            for (int i = 0; i < colParts; i++) {
                Entity e = cp[i];
                if (e == null || e == source || e.isRemoved() || e.isSpectator()) continue;
                AABB eb = e.getBoundingBox();
                if (eb.minX >= qMaxX || eb.maxX <= qMinX
                    || eb.minY >= qMaxY || eb.maxY <= qMinY
                    || eb.minZ >= qMaxZ || eb.maxZ <= qMinZ) continue;
                if (source != null ? !source.canCollideWith(e) : !EntitySoAAdapter.canBeCollidedWith(e)) continue;
                if (shapes == null) shapes = new ArrayList<>(4);
                shapes.add(Shapes.create(eb));
            }
        }
        if (addedCnt > 0) {
            final Entity[] added = this.midTickAdded;
            for (int i = 0; i < addedCnt; i++) {
                Entity e = added[i];
                if (e == null || e == source || e.isRemoved() || e.isSpectator() || e.level() != this.level) continue;
                AABB eb = e.getBoundingBox();
                if (eb.minX >= qMaxX || eb.maxX <= qMinX
                    || eb.minY >= qMaxY || eb.maxY <= qMinY
                    || eb.minZ >= qMaxZ || eb.maxZ <= qMinZ) continue;
                if (source != null ? !source.canCollideWith(e) : !EntitySoAAdapter.canBeCollidedWith(e)) continue;
                if (shapes == null) shapes = new ArrayList<>(4);
                shapes.add(Shapes.create(eb));
            }
        }
        return shapes != null ? shapes : List.of();
    }

    // =========================================================================
    // Phase 2: Zero-Copy Morton + f32 SIMD Spatial Query (with native PartEntity support!)
    // =========================================================================

    public List<Entity> queryRaw(Entity except, AABB bounds, Predicate<? super Entity> predicate) {
        if (!batchActive || capacityOverflow || !EntitySoAManager.isPhase2Query() || bounds == null) return null;
        queriesThisTick++;
        if (!gridBuilt) return null;

        float qMinX = Math.nextDown((float) bounds.minX);
        float qMinY = Math.nextDown((float) bounds.minY);
        float qMinZ = Math.nextDown((float) bounds.minZ);
        float qMaxX = Math.nextUp((float) bounds.maxX);
        float qMaxY = Math.nextUp((float) bounds.maxY);
        float qMaxZ = Math.nextUp((float) bounds.maxZ);

        int found = runSpatialQuery(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ, 0, 0);
        if (found < 0) return null;

        totalQueries++;
        totalQueryHits += found;

        boolean checkDirty = midTickDirtyCount > 0
            && bounds.maxX > dirtyMinX && bounds.minX < dirtyMaxX
            && bounds.maxY > dirtyMinY && bounds.minY < dirtyMaxY
            && bounds.maxZ > dirtyMinZ && bounds.minZ < dirtyMaxZ;
        boolean partsHit = tickParts.length > 0
            && bounds.maxX > partsMinX && bounds.minX < partsMaxX
            && bounds.maxY > partsMinY && bounds.minY < partsMaxY
            && bounds.maxZ > partsMinZ && bounds.minZ < partsMaxZ;
        if (found == 0 && !checkDirty && midTickAddedCount == 0 && !partsHit) {
            ArrayList<Entity> empty = new ArrayList<>(0);
            if (EntitySoAManager.isVerifyMode() && (totalQueries & 63L) == 0L) {
                verifyRawQuery(except, bounds, predicate, empty);
            }
            return empty;
        }

        ArrayList<Entity> result = found > 0
            ? new ArrayList<>(Math.min(found + 4, 512))
            : new ArrayList<>(4);
        final Entity[] ents = this.entities;
        final IntBuffer hits = this.hitsIntBuf;

        if (!checkDirty) {
            // Fast path: Morton grid guarantees every entity appears at most once (zero qStamp writes!)
            for (int k = 0; k < found; k++) {
                int id = hits.get(k);
                if (id < 0 || id >= count) continue;
                Entity e = ents[id];
                if (e == null || e == except || e.isRemoved()) continue;
                AABB eb = EntitySoAAdapter.boundingBox(e);
                if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                    || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                    || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
                if (predicate == null || predicate.test(e)) {
                    result.add(e);
                }
            }
        } else {
            int stamp = nextQueryStamp();
            final int[] qStamp = this.queryStamp;
            for (int k = 0; k < found; k++) {
                int id = hits.get(k);
                if (id < 0 || id >= count || qStamp[id] == stamp) continue;
                qStamp[id] = stamp;
                Entity e = ents[id];
                if (e == null || e == except || e.isRemoved()) continue;
                AABB eb = EntitySoAAdapter.boundingBox(e);
                if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                    || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                    || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
                if (predicate == null || predicate.test(e)) {
                    result.add(e);
                }
            }
            for (int k = 0; k < midTickDirtyCount; k++) {
                int id = midTickDirty[k];
                if (id < 0 || id >= count || qStamp[id] == stamp) continue;
                qStamp[id] = stamp;
                Entity e = ents[id];
                if (e == null || e == except || e.isRemoved()) continue;
                AABB eb = EntitySoAAdapter.boundingBox(e);
                if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                    || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                    || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
                if (predicate == null || predicate.test(e)) {
                    result.add(e);
                }
            }
        }
        for (int k = 0; k < midTickAddedCount; k++) {
            Entity e = midTickAdded[k];
            if (e == null || e == except || e.isRemoved() || e.level() != this.level) continue;
            AABB eb = EntitySoAAdapter.boundingBox(e);
            if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
            if (predicate == null || predicate.test(e)) {
                result.add(e);
            }
        }
        // Append matching multipart boss sub-parts only when bounds intersects partsBounds!
        if (partsHit) {
            EntitySoAAdapter.appendMatchingParts(this.tickParts, except, bounds, predicate, result);
        }

        if (EntitySoAManager.isVerifyMode() && (totalQueries & 63L) == 0L) {
            verifyRawQuery(except, bounds, predicate, result);
        }
        return result;
    }

    public <T extends Entity> List<T> queryTyped(
        EntityTypeTest<Entity, T> typeTest,
        AABB bounds,
        Predicate<? super T> predicate
    ) {
        if (!batchActive || capacityOverflow || !EntitySoAManager.isPhase2Query() || bounds == null || typeTest == null) return null;
        queriesThisTick++;
        if (!gridBuilt) return null;

        int reqMask = EntityCapabilities.requiredTypeMaskFor(typeTest.getBaseClass());
        boolean partsHit = tickParts.length > 0
            && bounds.maxX > partsMinX && bounds.minX < partsMaxX
            && bounds.maxY > partsMinY && bounds.minY < partsMaxY
            && bounds.maxZ > partsMinZ && bounds.minZ < partsMaxZ;

        // O(1) world-level type bitmask fast-reject before JNI!
        if (reqMask != 0 && (worldTypeMask & reqMask) != reqMask && midTickAddedCount == 0 && !partsHit) {
            totalQueries++;
            ArrayList<T> empty = new ArrayList<>(0);
            if (EntitySoAManager.isVerifyMode() && (totalQueries & 63L) == 0L) {
                verifyTypedQuery(typeTest, bounds, predicate, empty);
            }
            return empty;
        }

        float qMinX = Math.nextDown((float) bounds.minX);
        float qMinY = Math.nextDown((float) bounds.minY);
        float qMinZ = Math.nextDown((float) bounds.minZ);
        float qMaxX = Math.nextUp((float) bounds.maxX);
        float qMaxY = Math.nextUp((float) bounds.maxY);
        float qMaxZ = Math.nextUp((float) bounds.maxZ);

        int found = runSpatialQuery(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ, reqMask, 0);
        if (found < 0) return null;

        totalQueries++;
        totalQueryHits += found;

        boolean checkDirty = midTickDirtyCount > 0
            && bounds.maxX > dirtyMinX && bounds.minX < dirtyMaxX
            && bounds.maxY > dirtyMinY && bounds.minY < dirtyMaxY
            && bounds.maxZ > dirtyMinZ && bounds.minZ < dirtyMaxZ;
        if (found == 0 && !checkDirty && midTickAddedCount == 0 && !partsHit) {
            ArrayList<T> empty = new ArrayList<>(0);
            if (EntitySoAManager.isVerifyMode() && (totalQueries & 63L) == 0L) {
                verifyTypedQuery(typeTest, bounds, predicate, empty);
            }
            return empty;
        }

        ArrayList<T> result = found > 0
            ? new ArrayList<>(Math.min(found + 4, 512))
            : new ArrayList<>(4);
        final Entity[] ents = this.entities;
        final IntBuffer hits = this.hitsIntBuf;

        if (!checkDirty) {
            for (int k = 0; k < found; k++) {
                int id = hits.get(k);
                if (id < 0 || id >= count) continue;
                Entity e = ents[id];
                if (e == null || e.isRemoved()) continue;
                AABB eb = EntitySoAAdapter.boundingBox(e);
                if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                    || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                    || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
                T cast = typeTest.tryCast(e);
                if (cast == null) continue;
                if (predicate == null || predicate.test(cast)) {
                    result.add(cast);
                }
            }
        } else {
            int stamp = nextQueryStamp();
            final int[] qStamp = this.queryStamp;
            for (int k = 0; k < found; k++) {
                int id = hits.get(k);
                if (id < 0 || id >= count || qStamp[id] == stamp) continue;
                qStamp[id] = stamp;
                Entity e = ents[id];
                if (e == null || e.isRemoved()) continue;
                AABB eb = EntitySoAAdapter.boundingBox(e);
                if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                    || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                    || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
                T cast = typeTest.tryCast(e);
                if (cast == null) continue;
                if (predicate == null || predicate.test(cast)) {
                    result.add(cast);
                }
            }
            for (int k = 0; k < midTickDirtyCount; k++) {
                int id = midTickDirty[k];
                if (id < 0 || id >= count || qStamp[id] == stamp) continue;
                qStamp[id] = stamp;
                Entity e = ents[id];
                if (e == null || e.isRemoved()) continue;
                AABB eb = EntitySoAAdapter.boundingBox(e);
                if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                    || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                    || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
                T cast = typeTest.tryCast(e);
                if (cast == null) continue;
                if (predicate == null || predicate.test(cast)) {
                    result.add(cast);
                }
            }
        }
        for (int k = 0; k < midTickAddedCount; k++) {
            Entity e = midTickAdded[k];
            if (e == null || e.isRemoved() || e.level() != this.level) continue;
            AABB eb = EntitySoAAdapter.boundingBox(e);
            if (eb.minX >= bounds.maxX || eb.maxX <= bounds.minX
                || eb.minY >= bounds.maxY || eb.maxY <= bounds.minY
                || eb.minZ >= bounds.maxZ || eb.maxZ <= bounds.minZ) continue;
            T cast = typeTest.tryCast(e);
            if (cast == null) continue;
            if (predicate == null || predicate.test(cast)) {
                result.add(cast);
            }
        }
        if (partsHit) {
            EntitySoAAdapter.appendMatchingPartsTyped(this.tickParts, typeTest, bounds, predicate, result);
        }

        if (EntitySoAManager.isVerifyMode() && (totalQueries & 63L) == 0L) {
            verifyTypedQuery(typeTest, bounds, predicate, result);
        }
        return result;
    }

    private int runSpatialQuery(
        float qMinX, float qMinY, float qMinZ,
        float qMaxX, float qMaxY, float qMaxZ,
        int reqMask, int excMask
    ) {
        if (nativeBatchUsed) {
            if (usePtrQuery) {
                int res = NativeBridge.soaQueryAabbPtr(
                    gridAddr, gridCapBytes, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ,
                    reqMask, excMask, hitsAddr, capacity
                );
                Reference.reachabilityFence(gridBuf);
                Reference.reachabilityFence(hitsBuf);
                if (res != -2) return res;
                usePtrQuery = false;
            }
            return NativeBridge.soaQueryAabb(
                gridBuf, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ,
                reqMask, excMask, hitsBuf, capacity
            );
        }
        return runJavaSpatialQuery(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ, reqMask, excMask);
    }

    private int nextQueryStamp() {
        int next = ++currentQueryStamp;
        if (next == 0) {
            Arrays.fill(queryStamp, 0);
            next = ++currentQueryStamp;
        }
        return next;
    }

    // =========================================================================
    // Phase 3: Batch NearestPlayer O(1) Lookups (Despawn, DAB)
    // =========================================================================

    public ServerPlayer nearestPlayer(Entity entity, double maxDistance) {
        if (!batchActive || !EntitySoAManager.isPhase3NearestPlayer()) return null;
        if (activePlayerCount == 0) return null;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        if (acc.nephritis$soaStore() != this) return null;
        int id = acc.nephritis$soaId();
        if (id < 0 || id >= count) return null;
        EntityCapabilities cap = caps[id];
        if (cap == null || !cap.canNearestPlayer) return null;
        if ((dirtyFlagsBuf.get(id) & EntitySoALayout.DIRTY_NEAREST_PLAYER) == 0) return null;

        int pIdx = nearestPlayerIdxBuf.get(id);
        if (pIdx < 0 || pIdx >= activePlayerCount) return null;
        ServerPlayer sp = activePlayers[pIdx];
        if (sp == null || sp.isRemoved() || sp.isSpectator() || sp.level() != this.level) return null;

        if (maxDistance >= 0.0D) {
            float dSq = nearestPlayerDistSqBuf.get(id);
            double maxSq = maxDistance * maxDistance;
            if ((double) dSq >= maxSq) return null;
        }
        totalNearestHits++;
        return sp;
    }

    public float nearestPlayerDistSq(Entity entity) {
        if (!batchActive || !EntitySoAManager.isPhase3NearestPlayer()) return -1.0f;
        if (activePlayerCount == 0) return Float.MAX_VALUE;
        EntitySoAAccess acc = (EntitySoAAccess) entity;
        if (acc.nephritis$soaStore() != this) return -1.0f;
        int id = acc.nephritis$soaId();
        if (id < 0 || id >= count) return -1.0f;
        if ((dirtyFlagsBuf.get(id) & EntitySoALayout.DIRTY_NEAREST_PLAYER) == 0) return -1.0f;
        totalNearestHits++;
        return nearestPlayerDistSqBuf.get(id);
    }

    public boolean hasZeroPlayers() {
        return batchActive && EntitySoAManager.isPhase3NearestPlayer() && activePlayerCount == 0;
    }

    // =========================================================================
    // Phase 4: Soft Event-Driven Adaptive Sleep (Tier 0 only, instant wake-up)
    // =========================================================================

    public boolean shouldSoftSleep(Mob mob) {
        if (!anySleepingThisTick || !batchActive || !EntitySoAManager.isPhase4AdaptiveSleep()) return false;
        EntitySoAAccess acc = (EntitySoAAccess) mob;
        if (acc.nephritis$soaStore() != this) return false;
        int id = acc.nephritis$soaId();
        if (id < 0 || id >= count) return false;

        byte dirty = dirtyFlagsBuf.get(id);
        if ((dirty & EntitySoALayout.DIRTY_IDLE_SLEEP) == 0) return false;

        EntityCapabilities cap = caps[id];
        if (cap == null || !cap.canAdaptiveSleep()) return false;

        if (mob.hurtTime > 0
            || mob.getTarget() != null
            || mob.tickCount < 20
            || EntitySoAAdapter.isLeashedFast(mob)
            || mob.isVehicle()
            || mob.isPassenger()
            || mob.isInWater()
            || mob.isInLava()
            || wakeTicks[id] >= lastBatchTick) {
            dirtyFlagsBuf.put(id, (byte) (dirty & ~EntitySoALayout.DIRTY_IDLE_SLEEP));
            return false;
        }
        if (blocksChangedThisTick && level instanceof ChangeLogHolder holder) {
            Vec3 pos = mob.position();
            int bx = Mth.floor(pos.x);
            int by = Mth.floor(pos.y);
            int bz = Mth.floor(pos.z);
            ChangeLog log = holder.nephritis$pathChangeLog();
            if (log.anyInBox(Math.max(0L, lastChangeLogHead - 64L), bx - 4, by - 4, bz - 4, bx + 4, by + 4, bz + 4)) {
                wakeTicks[id] = lastBatchTick + 20;
                dirtyFlagsBuf.put(id, (byte) (dirty & ~EntitySoALayout.DIRTY_IDLE_SLEEP));
                return false;
            }
        }
        if (((mob.tickCount + EntitySoAAdapter.entityId(mob)) & 3) == 0) {
            return false;
        }
        totalSleepSkips++;
        return true;
    }

    // =========================================================================
    // Java Fallback Batch (when native SoA symbols unavailable on Linux/macOS)
    // =========================================================================

    private boolean runJavaFallbackBatch(int n, int pCount, int batchFlags) {
        final ByteBuffer hot = this.hotBuf;
        for (int i = 0; i < n; i++) {
            dirtyFlagsBuf.put(i, (byte) 0);
            pushOutXBuf.put(i, 0.0f);
            pushOutZBuf.put(i, 0.0f);
            crammingCountBuf.put(i, 0);
            neighborCountBuf.put(i, 0);
        }

        int tblSize = Math.min(tableSize, Math.max(256, Integer.highestOneBit(Math.max(1, n * 2 - 1)) << 1));
        if (fbCellsHead == null || fbCellsHead.length < tblSize) {
            fbCellsHead = new int[tblSize];
            fbCellsKey = new long[tblSize];
        }
        if (fbCellsNext == null || fbCellsNext.length < capacity) {
            fbCellsNext = new int[capacity];
        }
        Arrays.fill(fbCellsHead, 0, tblSize, -1);
        fbTableMask = tblSize - 1;
        double invCell = 1.0D / CELL_SIZE;

        for (int i = 0; i < n; i++) {
            int off = i * REC_BYTES;
            int cx = Mth.floor(hot.getDouble(off + OFF_X) * invCell);
            int cz = Mth.floor(hot.getDouble(off + OFF_Z) * invCell);
            long key = (((long) cz) << 32) ^ (cx & 0xFFFF_FFFFL);
            int slot = hashKey(key, fbTableMask);
            while (fbCellsHead[slot] != -1 && fbCellsKey[slot] != key) {
                slot = (slot + 1) & fbTableMask;
            }
            fbCellsKey[slot] = key;
            fbCellsNext[i] = fbCellsHead[slot];
            fbCellsHead[slot] = i;
        }

        if ((batchFlags & EntitySoALayout.BATCH_DO_CRAM) != 0) {
            double[] ax = new double[n];
            double[] az = new double[n];
            int[] ac = new int[n];
            boolean[] fbPush = new boolean[n];

            for (int i = 0; i < n; i++) {
                int offI = i * REC_BYTES;
                int fi = hot.getInt(offI + OFF_FLAGS);
                if ((fi & EntitySoALayout.FLAG_ALIVE) == 0 || (fi & EntitySoALayout.FLAG_NO_PHYSICS) != 0) continue;
                boolean mobI = (fi & EntitySoALayout.FLAG_IS_MOB) != 0;
                boolean pushI = (fi & EntitySoALayout.FLAG_PUSHABLE) != 0;
                boolean vehI = (fi & EntitySoALayout.FLAG_VEHICLE) != 0;
                if (!mobI && !pushI && !vehI) continue;
                boolean t2I = !mobI || ((fi & EntitySoALayout.TIER_MASK) >> EntitySoALayout.TIER_SHIFT) == EntitySoALayout.TIER_2_SHADOW;

                double xi = hot.getDouble(offI + OFF_X), zi = hot.getDouble(offI + OFF_Z), hi = hot.getDouble(offI + OFF_HALF_W);
                double minYi = hot.getDouble(offI + OFF_BOX_MIN_Y), maxYi = hot.getDouble(offI + OFF_BOX_MAX_Y);
                int rootI = hot.getInt(offI + OFF_ROOT_ID);
                int cx = Mth.floor(xi * invCell);
                int cz = Mth.floor(zi * invCell);

                for (int ox = -1; ox <= 1; ox++) {
                    for (int oz = -1; oz <= 1; oz++) {
                        long key = (((long) (cz + oz)) << 32) ^ ((cx + ox) & 0xFFFF_FFFFL);
                        int slot = hashKey(key, fbTableMask);
                        int head = -1;
                        for (int step = 0; step < tblSize; step++) {
                            int h = fbCellsHead[slot];
                            if (h == -1) break;
                            if (fbCellsKey[slot] == key) { head = h; break; }
                            slot = (slot + 1) & fbTableMask;
                        }
                        for (int j = head; j >= 0; j = fbCellsNext[j]) {
                            if (j <= i) continue;
                            int offJ = j * REC_BYTES;
                            int fj = hot.getInt(offJ + OFF_FLAGS);
                            if ((fj & EntitySoALayout.FLAG_ALIVE) == 0 || (fj & EntitySoALayout.FLAG_NO_PHYSICS) != 0) continue;
                            boolean mobJ = (fj & EntitySoALayout.FLAG_IS_MOB) != 0;
                            boolean pushJ = (fj & EntitySoALayout.FLAG_PUSHABLE) != 0;
                            boolean vehJ = (fj & EntitySoALayout.FLAG_VEHICLE) != 0;
                            if (!mobJ && !pushJ && !vehJ) continue;
                            if (rootI == hot.getInt(offJ + OFF_ROOT_ID)) continue;

                            double dx = hot.getDouble(offJ + OFF_X) - xi;
                            double dz = hot.getDouble(offJ + OFF_Z) - zi;
                            double hs = hi + hot.getDouble(offJ + OFF_HALF_W);
                            if (Math.abs(dx) >= hs || Math.abs(dz) >= hs) continue;
                            if (!(minYi < hot.getDouble(offJ + OFF_BOX_MAX_Y) && hot.getDouble(offJ + OFF_BOX_MIN_Y) < maxYi)) continue;

                            neighborCountBuf.put(i, neighborCountBuf.get(i) + 1);
                            neighborCountBuf.put(j, neighborCountBuf.get(j) + 1);

                            boolean t2J = !mobJ || ((fj & EntitySoALayout.TIER_MASK) >> EntitySoALayout.TIER_SHIFT) == EntitySoALayout.TIER_2_SHADOW;
                            if (t2I || t2J) {
                                if (!t2I) fbPush[i] = true;
                                if (!t2J) fbPush[j] = true;
                                continue;
                            }
                            if (pushJ && (fj & EntitySoALayout.FLAG_PASSENGER) == 0) ac[i]++;
                            if (pushI && (fi & EntitySoALayout.FLAG_PASSENGER) == 0) ac[j]++;
                            double f = Math.max(Math.abs(dx), Math.abs(dz));
                            if (f < MIN_CONTACT) continue;
                            double sf = Math.sqrt(f);
                            double g = Math.min(1.0D, 1.0D / sf);
                            double s = g * PUSH_SCALE * VANILLA_PAIR_FACTOR / sf;
                            double pdx = dx * s;
                            double pdz = dz * s;
                            if (pushI && !vehI) { ax[i] -= pdx; az[i] -= pdz; }
                            if (pushJ && !vehJ) { ax[j] += pdx; az[j] += pdz; }
                        }
                    }
                }
            }
            for (int i = 0; i < n; i++) {
                byte d = dirtyFlagsBuf.get(i);
                if (fbPush[i]) {
                    dirtyFlagsBuf.put(i, (byte) (d | EntitySoALayout.DIRTY_FALLBACK_PUSH));
                    continue;
                }
                if (ax[i] != 0.0D || az[i] != 0.0D) {
                    pushOutXBuf.put(i, (float) ax[i]);
                    pushOutZBuf.put(i, (float) az[i]);
                    d |= EntitySoALayout.DIRTY_PUSH;
                }
                if (ac[i] > 0) {
                    crammingCountBuf.put(i, ac[i]);
                    d |= EntitySoALayout.DIRTY_CRAM;
                }
                dirtyFlagsBuf.put(i, d);
            }
        }

        if ((batchFlags & EntitySoALayout.BATCH_DO_NEAREST) != 0) {
            if (pCount == 0) {
                for (int i = 0; i < n; i++) {
                    nearestPlayerIdxBuf.put(i, -1);
                    nearestPlayerDistSqBuf.put(i, Float.MAX_VALUE);
                }
            } else {
                for (int i = 0; i < n; i++) {
                    int off = i * REC_BYTES;
                    double ex = hot.getDouble(off + OFF_X), ey = hot.getDouble(off + OFF_Y), ez = hot.getDouble(off + OFF_Z);
                    double best = Double.MAX_VALUE;
                    int bestP = -1;
                    for (int p = 0; p < pCount; p++) {
                        double dx = ex - playerXBuf.get(p);
                        double dy = ey - playerYBuf.get(p);
                        double dz = ez - playerZBuf.get(p);
                        double d2 = dx * dx + dy * dy + dz * dz;
                        if (d2 < best) { best = d2; bestP = p; }
                    }
                    nearestPlayerIdxBuf.put(i, bestP);
                    nearestPlayerDistSqBuf.put(i, bestP >= 0 ? (float) best : Float.MAX_VALUE);
                    if (bestP >= 0) {
                        dirtyFlagsBuf.put(i, (byte) (dirtyFlagsBuf.get(i) | EntitySoALayout.DIRTY_NEAREST_PLAYER));
                    }
                }
            }
        }

        boolean anySleep = false;
        if ((batchFlags & EntitySoALayout.BATCH_DO_SLEEP) != 0
            && (pCount > 0 || (batchFlags & EntitySoALayout.BATCH_SLEEP_NO_PLAYERS) != 0)) {
            int req = EntitySoALayout.FLAG_ALIVE | EntitySoALayout.FLAG_ON_GROUND | EntitySoALayout.FLAG_IS_MOB;
            int forbid = EntitySoALayout.FLAG_NO_PHYSICS | EntitySoALayout.FLAG_VEHICLE
                | EntitySoALayout.FLAG_PASSENGER | EntitySoALayout.FLAG_IN_FLUID
                | EntitySoALayout.FLAG_HAS_TARGET | EntitySoALayout.FLAG_WAKE_LOCK
                | EntitySoALayout.FLAG_MOVING | EntitySoALayout.TIER_MASK;
            for (int i = 0; i < n; i++) {
                if ((hot.getInt(i * REC_BYTES + OFF_FLAGS) & (req | forbid)) != req) continue;
                if (neighborCountBuf.get(i) != 0 || crammingCountBuf.get(i) != 0) continue;
                if (pCount > 0 && nearestPlayerDistSqBuf.get(i) <= SLEEP_DIST_SQ) continue;
                dirtyFlagsBuf.put(i, (byte) (dirtyFlagsBuf.get(i) | EntitySoALayout.DIRTY_IDLE_SLEEP));
                anySleep = true;
            }
        }
        return anySleep;
    }

    private int runJavaSpatialQuery(
        float qMinX, float qMinY, float qMinZ,
        float qMaxX, float qMaxY, float qMaxZ,
        int reqMask, int excMask
    ) {
        final ByteBuffer hot = this.hotBuf;
        final float pad = MOVE_PAD + 1.0e-3f;
        int written = 0;
        for (int i = 0; i < count; i++) {
            int off = i * REC_BYTES;
            int tm = hot.getInt(off + OFF_TYPE_MASK);
            if ((tm & reqMask) != reqMask || (tm & excMask) != 0) continue;
            if (hot.getFloat(off + OFF_MIN_X) - pad < qMaxX && hot.getFloat(off + OFF_MAX_X) + pad > qMinX
                && (float) hot.getDouble(off + OFF_BOX_MIN_Y) - pad < qMaxY && (float) hot.getDouble(off + OFF_BOX_MAX_Y) + pad > qMinY
                && hot.getFloat(off + OFF_MIN_Z) - pad < qMaxZ && hot.getFloat(off + OFF_MAX_Z) + pad > qMinZ) {
                if (written >= capacity) return -1;
                hitsIntBuf.put(written++, i);
            }
        }
        return written;
    }

    private static int hashKey(long key, int mask) {
        long x = key;
        x ^= x >>> 33;
        x *= 0xff51afd7ed558ccdL;
        x ^= x >>> 33;
        x *= 0xc4ceb9fe1a85ec53L;
        x ^= x >>> 33;
        return ((int) x) & mask;
    }

    // =========================================================================
    // Step 5: Differential Verification & Live AABB Drift Detection
    // =========================================================================

    private void verifySampledCramming() {
        if (!EntitySoAManager.isPhase1Cramming() || count == 0) return;
        final ByteBuffer hot = this.hotBuf;
        int samples = Math.min(count, 16);
        int step = Math.max(1, count / samples);
        for (int i = 0; i < count; i += step) {
            Entity e = entities[i];
            if (e == null || caps[i].tier() == EntitySoALayout.TIER_2_SHADOW) continue;
            byte dirty = dirtyFlagsBuf.get(i);
            if ((dirty & EntitySoALayout.DIRTY_FALLBACK_PUSH) != 0) continue;
            int offI = i * REC_BYTES;
            int fi = hot.getInt(offI + OFF_FLAGS);
            if ((fi & EntitySoALayout.FLAG_ALIVE) == 0 || (fi & EntitySoALayout.FLAG_NO_PHYSICS) != 0) continue;

            double refDx = 0.0D, refDz = 0.0D;
            int refCram = 0;
            double xi = hot.getDouble(offI + OFF_X), zi = hot.getDouble(offI + OFF_Z), hi = hot.getDouble(offI + OFF_HALF_W);
            double minYi = hot.getDouble(offI + OFF_BOX_MIN_Y), maxYi = hot.getDouble(offI + OFF_BOX_MAX_Y);
            int rootI = hot.getInt(offI + OFF_ROOT_ID);
            boolean pushI = (fi & EntitySoALayout.FLAG_PUSHABLE) != 0 && (fi & EntitySoALayout.FLAG_VEHICLE) == 0;

            for (int j = 0; j < count; j++) {
                if (j == i) continue;
                int offJ = j * REC_BYTES;
                int fj = hot.getInt(offJ + OFF_FLAGS);
                if ((fj & EntitySoALayout.FLAG_ALIVE) == 0 || (fj & EntitySoALayout.FLAG_NO_PHYSICS) != 0) continue;
                boolean mobJ = (fj & EntitySoALayout.FLAG_IS_MOB) != 0;
                boolean pushJ = (fj & EntitySoALayout.FLAG_PUSHABLE) != 0;
                boolean vehJ = (fj & EntitySoALayout.FLAG_VEHICLE) != 0;
                if (!mobJ && !pushJ && !vehJ) continue;
                if (rootI == hot.getInt(offJ + OFF_ROOT_ID)) continue;

                double dx = hot.getDouble(offJ + OFF_X) - xi;
                double dz = hot.getDouble(offJ + OFF_Z) - zi;
                double hs = hi + hot.getDouble(offJ + OFF_HALF_W);
                if (Math.abs(dx) >= hs || Math.abs(dz) >= hs) continue;
                if (!(minYi < hot.getDouble(offJ + OFF_BOX_MAX_Y) && hot.getDouble(offJ + OFF_BOX_MIN_Y) < maxYi)) continue;

                if (pushJ && (fj & EntitySoALayout.FLAG_PASSENGER) == 0) refCram++;
                double f = Math.max(Math.abs(dx), Math.abs(dz));
                if (f < MIN_CONTACT) continue;
                double sf = Math.sqrt(f);
                double g = Math.min(1.0D, 1.0D / sf);
                double s = g * PUSH_SCALE * VANILLA_PAIR_FACTOR / sf;
                if (pushI) {
                    refDx -= dx * s;
                    refDz -= dz * s;
                }
            }

            totalVerifyChecks++;
            double soaDx = (dirty & EntitySoALayout.DIRTY_PUSH) != 0 ? pushOutXBuf.get(i) : 0.0D;
            double soaDz = (dirty & EntitySoALayout.DIRTY_PUSH) != 0 ? pushOutZBuf.get(i) : 0.0D;
            int soaCram = (dirty & EntitySoALayout.DIRTY_CRAM) != 0 ? crammingCountBuf.get(i) : 0;
            if (Math.abs(soaDx - refDx) > VERIFY_TOLERANCE
                || Math.abs(soaDz - refDz) > VERIFY_TOLERANCE
                || soaCram != refCram) {
                totalVerifyMismatches++;
                Nephritis.LOGGER.warn(
                    "[Nephritis SoA Verify] pushEntities diff > 1e-5 for {}: soa=({}, {}, cram={}) ref=({}, {}, cram={})",
                    e.getClass().getName(), soaDx, soaDz, soaCram, refDx, refDz, refCram
                );
                caps[i].downgrade("Differential verify cramming mismatch");
            }
        }
    }

    private void verifyAabbDrift() {
        final ByteBuffer hot = this.hotBuf;
        for (int i = 0; i < count; i++) {
            Entity e = entities[i];
            if (e == null || e.isRemoved()) continue;
            byte dirty = dirtyFlagsBuf.get(i);
            if ((dirty & EntitySoALayout.DIRTY_MIDTICK_MOVED) != 0) continue;
            AABB box = EntitySoAAdapter.boundingBox(e);
            int off = i * REC_BYTES;
            if ((float) box.minX < hot.getFloat(off + OFF_MIN_X) - MOVE_PAD - 1.0e-3f
                || (float) box.maxX > hot.getFloat(off + OFF_MAX_X) + MOVE_PAD + 1.0e-3f
                || (float) box.minZ < hot.getFloat(off + OFF_MIN_Z) - MOVE_PAD - 1.0e-3f
                || (float) box.maxZ > hot.getFloat(off + OFF_MAX_Z) + MOVE_PAD + 1.0e-3f
                || box.minY < hot.getDouble(off + OFF_BOX_MIN_Y) - MOVE_PAD - 1.0e-3D
                || box.maxY > hot.getDouble(off + OFF_BOX_MAX_Y) + MOVE_PAD + 1.0e-3D) {
                totalVerifyMismatches++;
                caps[i].downgrade("AABB mutated outside setBoundingBox() lifecycle");
            }
        }
    }

    private void verifyRawQuery(Entity except, AABB bounds, Predicate<? super Entity> predicate, List<Entity> soaResult) {
        totalVerifyChecks++;
        List<Entity> vanilla = EntityQueryIndex.vanillaRaw(level, except, bounds, predicate);
        if (!sameEntities(soaResult, vanilla)) {
            totalVerifyMismatches++;
            String diffClass = firstDiffClass(soaResult, vanilla);
            Nephritis.LOGGER.warn(
                "[Nephritis SoA Verify] raw getEntities mismatch (soa={} vanilla={}, class={})",
                soaResult.size(), vanilla.size(), diffClass
            );
        }
    }

    private <T extends Entity> void verifyTypedQuery(
        EntityTypeTest<Entity, T> typeTest, AABB bounds, Predicate<? super T> predicate, List<T> soaResult
    ) {
        totalVerifyChecks++;
        List<T> vanilla = EntityQueryIndex.vanillaTyped(level, typeTest, bounds, predicate);
        if (!sameEntities(soaResult, vanilla)) {
            totalVerifyMismatches++;
            String diffClass = firstDiffClass(soaResult, vanilla);
            Nephritis.LOGGER.warn(
                "[Nephritis SoA Verify] typed getEntities mismatch for {} (soa={} vanilla={}, class={})",
                typeTest.getBaseClass().getSimpleName(), soaResult.size(), vanilla.size(), diffClass
            );
        }
    }

    private static boolean sameEntities(List<? extends Entity> a, List<? extends Entity> b) {
        if (a.size() != b.size()) return false;
        if (a.isEmpty()) return true;
        for (int i = 0; i < a.size(); i++) {
            Entity e = a.get(i);
            boolean found = false;
            for (int j = 0; j < b.size(); j++) {
                if (b.get(j) == e) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    private static String firstDiffClass(List<? extends Entity> a, List<? extends Entity> b) {
        for (Entity e : b) {
            if (!a.contains(e)) {
                AABB bb = EntitySoAAdapter.boundingBox(e);
                return e.getClass().getName() + String.format(java.util.Locale.ROOT, " (missing, w=%.2f)", bb.maxX - bb.minX);
            }
        }
        for (Entity e : a) {
            if (!b.contains(e)) {
                AABB bb = EntitySoAAdapter.boundingBox(e);
                return e.getClass().getName() + String.format(java.util.Locale.ROOT, " (extra, w=%.2f)", bb.maxX - bb.minX);
            }
        }
        return "unknown";
    }

    public void clear() {
        for (int i = 0; i < count; i++) {
            Entity e = entities[i];
            if (e != null) {
                EntitySoAAccess acc = (EntitySoAAccess) e;
                if (acc.nephritis$soaStore() == this) {
                    acc.nephritis$setSoaId(-1);
                    acc.nephritis$setSoaStore(null);
                }
            }
            entities[i] = null;
            caps[i] = null;
        }
        for (int i = 0; i < midTickAddedCount; i++) {
            midTickAdded[i] = null;
        }
        Arrays.fill(activePlayers, null);
        Arrays.fill(wakeTicks, -1);
        Arrays.fill(climbSecMeta, null);
        if (collidableCount > 0) {
            Arrays.fill(collidableEntities, 0, collidableCount, null);
        }
        setAnySleeping(false);
        tickParts = EntitySoAAdapter.EMPTY_PARTS;
        collidableParts = EntitySoAAdapter.EMPTY_PARTS;
        collidablePartsCount = 0;
        collidableCount = 0;
        worldTypeMask = 0;
        count = 0;
        activePlayerCount = 0;
        midTickAddedCount = 0;
        midTickDirtyCount = 0;
        pendingRemovalCount = 0;
        batchActive = false;
        gridBuilt = false;
        capacityOverflow = false;
        queriesThisTick = 0;
        gridWantedTicks = 0;
    }

    public String summary() {
        double avgUs = totalBatches == 0L ? 0.0D : (totalBatchNanos / 1000.0D) / totalBatches;
        return String.format(
            java.util.Locale.ROOT,
            "entities=%d (T0=%d, T1=%d, T2=%d) batches=%d (native=%d, java=%d, avg=%.1fus) pushed=%d crammed=%d fallback=%d queries=%d nearest=%d sleepSkips=%d pushFast=%d/%d verify=%d/%d",
            count, tier0Count, tier1Count, tier2Count,
            totalBatches, totalNativeBatches, totalJavaBatches, avgUs,
            totalPushed, totalCrammed, totalFallbacks, totalQueries, totalNearestHits, totalSleepSkips,
            totalPushFastHits, totalPushFastHits + totalPushFallbackMisses,
            totalVerifyMismatches, totalVerifyChecks
        );
    }

    public long totalBatches() { return totalBatches; }
    public long totalNativeBatches() { return totalNativeBatches; }
    public long totalBatchNanos() { return totalBatchNanos; }
    public long totalPushed() { return totalPushed; }
    public long totalQueries() { return totalQueries; }
    public long totalNearestHits() { return totalNearestHits; }
    public long totalSleepSkips() { return totalSleepSkips; }
    public long totalVerifyChecks() { return totalVerifyChecks; }
    public long totalVerifyMismatches() { return totalVerifyMismatches; }
    public int tier0Count() { return tier0Count; }
    public int tier1Count() { return tier1Count; }
    public int tier2Count() { return tier2Count; }
}
