package me.nakoulaf4.nephritis.network;

import java.util.Arrays;

/**
 * Pure-Java 3-Tier BitsetSoA entity visibility tracker (zero Minecraft imports).
 *
 * Combines 3-tier incremental per-player AreaMaps (r=5 for <=64b mobs, r=9 for <=128b,
 * r=vd+1 for >128b / ridden vehicles), structure-of-arrays entity & player layouts,
 * dynamically sized long[] bitsets (1 word for <=64 players, grows seamlessly beyond 512),
 * AND-NOT bulk despawn, and TZCNT (Long.numberOfTrailingZeros) dirty-filtered candidate loops.
 *
 * Vanilla-compatible invariants:
 * - Chunk-readiness & cylindrical ChunkTrackingView gate delegated via Host.isChunkTracked
 *   only for candidates passing Euclidean distance + broadcast checks (or currently seen).
 * - Spectator bitmask fast-path + Host.broadcastToPlayer for ServerPlayer / custom entities.
 * - Dynamic tier promotion/demotion when effective range changes (e.g. passengers mount/dismount).
 * - Deferred swap-remove compaction for crash-proof re-entrant add/remove during callbacks.
 */
public final class BitsetTrackerCore {
    public static final int TIER0_MAX_RANGE = 64;
    public static final int TIER1_MAX_RANGE = 128;
    public static final int TIER0_CHUNK_RADIUS = 5;
    public static final int TIER1_CHUNK_RADIUS = 9;

    public interface Host {
        boolean isChunkTracked(int pid, int ecx, int ecz);
        boolean broadcastToPlayer(int entitySlot, int pid);
        void onSpawn(int entitySlot, int pid);
        void onDespawn(int entitySlot, int pid);
        void onSlotMoved(int oldSlot, int newSlot);
    }

    /** Zero-boxing open-addressed long -> int map for chunk keys. */
    static final class LongIntMap {
        private static final long EMPTY = Long.MIN_VALUE;
        private long[] keys;
        private int[] values;
        private int mask;
        private int size;
        private int resizeAt;

        LongIntMap(int initialPow2) {
            int cap = Math.max(16, Integer.highestOneBit(initialPow2 - 1) << 1);
            this.keys = new long[cap];
            this.values = new int[cap];
            Arrays.fill(this.keys, EMPTY);
            this.mask = cap - 1;
            this.resizeAt = (cap * 3) >>> 2;
        }

        private static int mix(long k) {
            long h = k * 0x9E3779B97F4A7C15L;
            return (int) (h ^ (h >>> 32));
        }

        int getOrDefault(long key, int defaultValue) {
            int idx = mix(key) & mask;
            while (true) {
                long k = keys[idx];
                if (k == key) return values[idx];
                if (k == EMPTY) return defaultValue;
                idx = (idx + 1) & mask;
            }
        }

        void put(long key, int val) {
            if (size >= resizeAt) rehash();
            int idx = mix(key) & mask;
            while (true) {
                long k = keys[idx];
                if (k == EMPTY) {
                    keys[idx] = key;
                    values[idx] = val;
                    size++;
                    return;
                }
                if (k == key) {
                    values[idx] = val;
                    return;
                }
                idx = (idx + 1) & mask;
            }
        }

        private void rehash() {
            long[] oldKeys = keys;
            int[] oldVals = values;
            int newCap = oldKeys.length << 1;
            long[] nk = new long[newCap];
            int[] nv = new int[newCap];
            Arrays.fill(nk, EMPTY);
            int nm = newCap - 1;
            for (int i = 0; i < oldKeys.length; i++) {
                long k = oldKeys[i];
                if (k != EMPTY) {
                    int idx = mix(k) & nm;
                    while (nk[idx] != EMPTY) idx = (idx + 1) & nm;
                    nk[idx] = k;
                    nv[idx] = oldVals[i];
                }
            }
            keys = nk;
            values = nv;
            mask = nm;
            resizeAt = (newCap * 3) >>> 2;
        }
    }

    static final class BitChunk {
        long[] mask;
        long[] addedThisTick;
        int addedTickId;
        long updateCount;
        int playerCount;

        BitChunk(int initialWords) {
            this.mask = new long[initialWords];
            this.addedThisTick = new long[initialWords];
        }

        void ensureWords(int needed) {
            if (mask.length < needed) {
                int next = Math.max(needed, mask.length << 1);
                mask = Arrays.copyOf(mask, next);
                addedThisTick = Arrays.copyOf(addedThisTick, next);
            }
        }
    }

    static final class BitNearbyArena {
        private final LongIntMap keyToId = new LongIntMap(256);
        BitChunk[] chunks = new BitChunk[64];
        int chunkCount = 1; // index 0 is empty sentinel

        BitNearbyArena() {
            chunks[0] = new BitChunk(1);
        }

        int getId(long key) {
            return keyToId.getOrDefault(key, 0);
        }

        int getOrCreate(long key, int words) {
            int existing = keyToId.getOrDefault(key, -1);
            if (existing >= 0) return existing;
            int id = chunkCount++;
            if (id >= chunks.length) {
                chunks = Arrays.copyOf(chunks, chunks.length << 1);
            }
            chunks[id] = new BitChunk(words);
            keyToId.put(key, id);
            return id;
        }

        void addPlayer(int pid, int cx, int cz, int tickId, int words) {
            int id = getOrCreate(chunkKey(cx, cz), words);
            BitChunk ch = chunks[id];
            int w = pid >>> 6;
            long bit = 1L << (pid & 63);
            ch.ensureWords(w + 1);
            if ((ch.mask[w] & bit) == 0L) {
                ch.mask[w] |= bit;
                ch.playerCount++;
                ch.updateCount++;
                if (ch.addedTickId != tickId) {
                    Arrays.fill(ch.addedThisTick, 0L);
                    ch.addedTickId = tickId;
                }
                ch.addedThisTick[w] |= bit;
            }
        }

        void removePlayer(int pid, int cx, int cz) {
            int id = keyToId.getOrDefault(chunkKey(cx, cz), -1);
            if (id <= 0) return;
            BitChunk ch = chunks[id];
            int w = pid >>> 6;
            if (w >= ch.mask.length) return;
            long bit = 1L << (pid & 63);
            if ((ch.mask[w] & bit) != 0L) {
                ch.mask[w] &= ~bit;
                ch.playerCount--;
                ch.updateCount++;
            }
        }

        void markPlayerRefreshed(int pid, int cx, int cz, int tickId) {
            int id = keyToId.getOrDefault(chunkKey(cx, cz), -1);
            if (id <= 0) return;
            BitChunk ch = chunks[id];
            int w = pid >>> 6;
            if (w >= ch.mask.length) return;
            long bit = 1L << (pid & 63);
            if ((ch.mask[w] & bit) != 0L) {
                ch.updateCount++;
                if (ch.addedTickId != tickId) {
                    Arrays.fill(ch.addedThisTick, 0L);
                    ch.addedTickId = tickId;
                }
                ch.addedThisTick[w] |= bit;
            }
        }
    }

    static final class AreaState {
        int lastX;
        int lastZ;
        int dist;
        boolean active;

        private static int sign(int v) {
            return 1 | (v >> 31);
        }

        void add(int pid, int cx, int cz, int d, BitNearbyArena arena, int tickId, int words) {
            this.lastX = cx;
            this.lastZ = cz;
            this.dist = d;
            this.active = true;
            for (int x = cx - d; x <= cx + d; x++) {
                for (int z = cz - d; z <= cz + d; z++) {
                    arena.addPlayer(pid, x, z, tickId, words);
                }
            }
        }

        void removeAll(int pid, BitNearbyArena arena) {
            if (!active) return;
            int fx = lastX, fz = lastZ, d = dist;
            this.active = false;
            for (int x = fx - d; x <= fx + d; x++) {
                for (int z = fz - d; z <= fz + d; z++) {
                    arena.removePlayer(pid, x, z);
                }
            }
        }

        void update(int pid, int toX, int toZ, int newDist, BitNearbyArena arena, int tickId, int words) {
            if (!active) {
                add(pid, toX, toZ, newDist, arena, tickId, words);
                return;
            }
            int fromX = this.lastX;
            int fromZ = this.lastZ;
            int oldDist = this.dist;
            if (fromX == toX && fromZ == toZ && oldDist == newDist) return;
            this.lastX = toX;
            this.lastZ = toZ;
            this.dist = newDist;

            int dx = toX - fromX;
            int dz = toZ - fromZ;
            int maxDist = Math.max(newDist, oldDist);
            if (oldDist != newDist || Math.max(Math.abs(dx), Math.abs(dz)) > 2 * maxDist) {
                for (int x = fromX - oldDist; x <= fromX + oldDist; x++) {
                    for (int z = fromZ - oldDist; z <= fromZ + oldDist; z++) {
                        arena.removePlayer(pid, x, z);
                    }
                }
                for (int x = toX - newDist; x <= toX + newDist; x++) {
                    for (int z = toZ - newDist; z <= toZ + newDist; z++) {
                        arena.addPlayer(pid, x, z, tickId, words);
                    }
                }
                return;
            }

            int up = sign(dz);
            int right = sign(dx);
            if (dx != 0) {
                int x = fromX + oldDist * right + right;
                int maxX = toX + oldDist * right + right;
                while (x != maxX) {
                    int z = toZ - oldDist * up;
                    int maxZ = fromZ + oldDist * up + up;
                    while (z != maxZ) {
                        arena.addPlayer(pid, x, z, tickId, words);
                        z += up;
                    }
                    x += right;
                }
            }
            if (dz != 0) {
                int x = toX - oldDist * right;
                int maxX = toX + oldDist * right + right;
                while (x != maxX) {
                    int z = fromZ + oldDist * up + up;
                    int maxZ = toZ + oldDist * up + up;
                    while (z != maxZ) {
                        arena.addPlayer(pid, x, z, tickId, words);
                        z += up;
                    }
                    x += right;
                }
            }
            if (dx != 0) {
                int x = fromX - oldDist * right;
                int maxX = toX - oldDist * right;
                while (x != maxX) {
                    int z = fromZ - oldDist * up;
                    int maxZ = fromZ + oldDist * up + up;
                    while (z != maxZ) {
                        arena.removePlayer(pid, x, z);
                        z += up;
                    }
                    x += right;
                }
            }
            if (dz != 0) {
                int x = toX - oldDist * right;
                int maxX = toX + oldDist * right + right;
                while (x != maxX) {
                    int z = fromZ - oldDist * up;
                    int maxZ = toZ - oldDist * up;
                    while (z != maxZ) {
                        arena.removePlayer(pid, x, z);
                        z += up;
                    }
                    x += right;
                }
            }
        }
    }

    public static long chunkKey(int cx, int cz) {
        return ((long) cx & 0xFFFFFFFFL) | (((long) cz & 0xFFFFFFFFL) << 32);
    }

    public static int tierForRange(int effectiveRange) {
        if (effectiveRange <= TIER0_MAX_RANGE) return 0;
        if (effectiveRange <= TIER1_MAX_RANGE) return 1;
        return 2;
    }

    private int stride = 1;
    private int activeWords = 1;
    private int pendingTickId = 2;

    // Player SoA indexed by pid in [0, playerHighWater)
    private int playerCap = 64;
    private int playerHighWater = 0;
    private int playerCount = 0;
    private int[] freePids = new int[32];
    private int freePidTop = 0;

    private double[] px = new double[playerCap];
    private double[] pz = new double[playerCap];
    private int[] pcx = new int[playerCap];
    private int[] pcz = new int[playerCap];
    private int[] pvd = new int[playerCap];
    private int[] pEntitySlot = new int[playerCap];
    private boolean[] pActive = new boolean[playerCap];
    private boolean[] pChunkOrVdChanged = new boolean[playerCap];
    private AreaState[] pArea0 = new AreaState[playerCap];
    private AreaState[] pArea1 = new AreaState[playerCap];
    private AreaState[] pArea2 = new AreaState[playerCap];

    private long[] activePlayerMask = new long[1];
    private long[] movedPlayerMask = new long[1];
    private long[] spectatorMask = new long[1];
    private boolean anyPlayerMoved;
    private boolean anyPlayerChunkChanged;

    // Entity SoA indexed by dense slot in [0, entityCount)
    private int entityCap = 256;
    private int entityCount = 0;
    private double[] ex = new double[entityCap];
    private double[] ez = new double[entityCap];
    private int[] ecx = new int[entityCap];
    private int[] ecy = new int[entityCap];
    private int[] ecz = new int[entityCap];
    private int[] eEffRange = new int[entityCap];
    private double[] eRangeSq = new double[entityCap];
    private byte[] eTier = new byte[entityCap];
    private int[] eChunkId = new int[entityCap];
    private long[] eLastUpd = new long[entityCap];
    private int[] eSelfPid = new int[entityCap];
    private int[] eSeenCount = new int[entityCap];
    private boolean[] eMoved = new boolean[entityCap];
    private boolean[] eChunkChanged = new boolean[entityCap];
    private boolean[] eSectionChanged = new boolean[entityCap];
    private boolean[] eCustomBroadcast = new boolean[entityCap];
    private boolean[] eSpectatorOnly = new boolean[entityCap];
    private boolean[] eAlive = new boolean[entityCap];
    private long[] seenBits = new long[entityCap * stride];

    private boolean inTick;
    private int[] deferredDead = new int[32];
    private int deferredDeadCount = 0;

    private final BitNearbyArena arena0 = new BitNearbyArena();
    private final BitNearbyArena arena1 = new BitNearbyArena();
    private final BitNearbyArena arena2 = new BitNearbyArena();

    public BitsetTrackerCore() {
        Arrays.fill(pEntitySlot, -1);
    }

    public int playerCount() {
        return playerCount;
    }

    public int entityCount() {
        return entityCount;
    }

    public int stride() {
        return stride;
    }

    public int activeWords() {
        return activeWords;
    }

    public int playerEntitySlot(int pid) {
        return (pid >= 0 && pid < playerHighWater) ? pEntitySlot[pid] : -1;
    }

    public boolean isSeen(int entitySlot, int pid) {
        if (entitySlot < 0 || entitySlot >= entityCount || pid < 0) return false;
        int w = pid >>> 6;
        if (w >= stride) return false;
        return (seenBits[entitySlot * stride + w] & (1L << (pid & 63))) != 0L;
    }

    public int seenCount(int entitySlot) {
        return (entitySlot >= 0 && entitySlot < entityCount) ? eSeenCount[entitySlot] : 0;
    }

    public boolean consumeSectionChanged(int entitySlot) {
        if (entitySlot < 0 || entitySlot >= entityCount) return false;
        boolean was = eSectionChanged[entitySlot];
        eSectionChanged[entitySlot] = false;
        return was;
    }

    public int entityChunkX(int entitySlot) {
        return ecx[entitySlot];
    }

    public int entitySectionY(int entitySlot) {
        return ecy[entitySlot];
    }

    public int entityChunkZ(int entitySlot) {
        return ecz[entitySlot];
    }

    public int addPlayer(double x, double z, int viewDistance, boolean spectator) {
        int pid;
        if (freePidTop > 0) {
            pid = freePids[--freePidTop];
        } else {
            pid = playerHighWater++;
            ensurePlayerCap(pid + 1);
        }
        int neededWords = (pid >>> 6) + 1;
        if (neededWords > stride) {
            growStride(neededWords);
        }
        if (neededWords > activeWords) {
            activeWords = neededWords;
        }
        int cx = ((int) Math.floor(x)) >> 4;
        int cz = ((int) Math.floor(z)) >> 4;
        px[pid] = x;
        pz[pid] = z;
        pcx[pid] = cx;
        pcz[pid] = cz;
        pvd[pid] = Math.max(1, viewDistance);
        pEntitySlot[pid] = -1;
        pActive[pid] = true;
        pChunkOrVdChanged[pid] = false;
        playerCount++;

        int w = pid >>> 6;
        long bit = 1L << (pid & 63);
        activePlayerMask[w] |= bit;
        movedPlayerMask[w] |= bit;
        if (spectator) {
            spectatorMask[w] |= bit;
        } else {
            spectatorMask[w] &= ~bit;
        }
        anyPlayerMoved = true;

        if (pArea0[pid] == null) {
            pArea0[pid] = new AreaState();
            pArea1[pid] = new AreaState();
            pArea2[pid] = new AreaState();
        }
        int vd = pvd[pid];
        pArea0[pid].add(pid, cx, cz, Math.min(TIER0_CHUNK_RADIUS, vd + 1), arena0, pendingTickId, activeWords);
        pArea1[pid].add(pid, cx, cz, Math.min(TIER1_CHUNK_RADIUS, vd + 1), arena1, pendingTickId, activeWords);
        pArea2[pid].add(pid, cx, cz, vd + 1, arena2, pendingTickId, activeWords);
        return pid;
    }

    public void removePlayer(int pid, Host host) {
        if (pid < 0 || pid >= playerHighWater || !pActive[pid]) return;
        pActive[pid] = false;
        pChunkOrVdChanged[pid] = false;
        pEntitySlot[pid] = -1;
        playerCount--;

        int w = pid >>> 6;
        long bit = 1L << (pid & 63);
        activePlayerMask[w] &= ~bit;
        movedPlayerMask[w] &= ~bit;
        spectatorMask[w] &= ~bit;

        if (pArea0[pid] != null) {
            pArea0[pid].removeAll(pid, arena0);
            pArea1[pid].removeAll(pid, arena1);
            pArea2[pid].removeAll(pid, arena2);
        }

        // Clear seen bit only on entities actually watching pid
        int s = stride;
        for (int i = 0; i < entityCount; i++) {
            if (!eAlive[i] || eSeenCount[i] == 0) continue;
            int idx = i * s + w;
            if ((seenBits[idx] & bit) != 0L) {
                seenBits[idx] &= ~bit;
                eSeenCount[i]--;
                if (host != null) host.onDespawn(i, pid);
            }
        }

        if (freePidTop >= freePids.length) {
            freePids = Arrays.copyOf(freePids, freePids.length << 1);
        }
        freePids[freePidTop++] = pid;
        recomputeActiveWords();
    }

    public void updatePlayerInput(int pid, double x, double z, int viewDistance, boolean spectator) {
        if (pid < 0 || pid >= playerHighWater || !pActive[pid]) return;
        int clampedVd = Math.max(1, viewDistance);
        int ncx = ((int) Math.floor(x)) >> 4;
        int ncz = ((int) Math.floor(z)) >> 4;
        int w = pid >>> 6;
        long bit = 1L << (pid & 63);

        boolean posChanged = (x != px[pid] || z != pz[pid]);
        boolean chunkOrVd = (ncx != pcx[pid] || ncz != pcz[pid] || clampedVd != pvd[pid]);
        boolean wasSpec = (spectatorMask[w] & bit) != 0L;
        boolean specFlipped = (spectator != wasSpec);

        if (posChanged) {
            px[pid] = x;
            pz[pid] = z;
        }
        if (chunkOrVd) {
            pcx[pid] = ncx;
            pcz[pid] = ncz;
            pvd[pid] = clampedVd;
            pChunkOrVdChanged[pid] = true;
            anyPlayerChunkChanged = true;
        }
        if (specFlipped) {
            if (spectator) spectatorMask[w] |= bit;
            else spectatorMask[w] &= ~bit;
            int ownSlot = pEntitySlot[pid];
            if (ownSlot >= 0 && ownSlot < entityCount && eAlive[ownSlot]) {
                eSpectatorOnly[ownSlot] = spectator;
                eMoved[ownSlot] = true;
            }
        }
        if (posChanged || chunkOrVd || specFlipped) {
            movedPlayerMask[w] |= bit;
            anyPlayerMoved = true;
        }
    }

    public void markPlayerMoved(int pid, double x, double z) {
        if (pid < 0 || pid >= playerHighWater || !pActive[pid]) return;
        int ncx = ((int) Math.floor(x)) >> 4;
        int ncz = ((int) Math.floor(z)) >> 4;
        px[pid] = x;
        pz[pid] = z;
        if (ncx != pcx[pid] || ncz != pcz[pid]) {
            pcx[pid] = ncx;
            pcz[pid] = ncz;
            pChunkOrVdChanged[pid] = true;
            anyPlayerChunkChanged = true;
        }
        movedPlayerMask[pid >>> 6] |= 1L << (pid & 63);
        anyPlayerMoved = true;
    }

    public void onPlayerChunkChanged(int pid, int cx, int cz) {
        if (pid < 0 || pid >= playerHighWater || !pActive[pid]) return;
        arena0.markPlayerRefreshed(pid, cx, cz, pendingTickId);
        arena1.markPlayerRefreshed(pid, cx, cz, pendingTickId);
        arena2.markPlayerRefreshed(pid, cx, cz, pendingTickId);
    }

    public int addEntity(double x, double y, double z, int effectiveRange, int selfPid,
                         boolean customBroadcast, boolean spectatorOnly) {
        int slot = entityCount++;
        ensureEntityCap(entityCount);
        int cx = ((int) Math.floor(x)) >> 4;
        int cy = ((int) Math.floor(y)) >> 4;
        int cz = ((int) Math.floor(z)) >> 4;
        int tier = tierForRange(effectiveRange);

        ex[slot] = x;
        ez[slot] = z;
        ecx[slot] = cx;
        ecy[slot] = cy;
        ecz[slot] = cz;
        eEffRange[slot] = effectiveRange;
        eRangeSq[slot] = (double) effectiveRange * (double) effectiveRange;
        eTier[slot] = (byte) tier;
        BitNearbyArena arena = arenaForTier(tier);
        eChunkId[slot] = arena.getOrCreate(chunkKey(cx, cz), activeWords);
        eLastUpd[slot] = 0L;
        eSelfPid[slot] = selfPid;
        eSeenCount[slot] = 0;
        eMoved[slot] = true;
        eChunkChanged[slot] = true;
        eSectionChanged[slot] = false;
        eCustomBroadcast[slot] = customBroadcast;
        eSpectatorOnly[slot] = spectatorOnly;
        eAlive[slot] = true;
        Arrays.fill(seenBits, slot * stride, (slot + 1) * stride, 0L);

        if (selfPid >= 0 && selfPid < playerHighWater) {
            pEntitySlot[selfPid] = slot;
        }
        return slot;
    }

    public void removeEntity(int slot, Host host) {
        if (slot < 0 || slot >= entityCount || !eAlive[slot]) return;
        int selfPid = eSelfPid[slot];
        if (selfPid >= 0 && selfPid < playerHighWater && pEntitySlot[selfPid] == slot) {
            pEntitySlot[selfPid] = -1;
        }
        eAlive[slot] = false;
        eSeenCount[slot] = 0;
        Arrays.fill(seenBits, slot * stride, (slot + 1) * stride, 0L);

        if (inTick) {
            if (deferredDeadCount >= deferredDead.length) {
                deferredDead = Arrays.copyOf(deferredDead, deferredDead.length << 1);
            }
            deferredDead[deferredDeadCount++] = slot;
            return;
        }
        swapRemove(slot, host);
    }

    public void updateEntityInput(int slot, double x, double y, double z, int effectiveRange,
                                  boolean spectatorOnly, boolean forceRecheck) {
        if (slot < 0 || slot >= entityCount || !eAlive[slot]) return;
        int ncx = ((int) Math.floor(x)) >> 4;
        int ncy = ((int) Math.floor(y)) >> 4;
        int ncz = ((int) Math.floor(z)) >> 4;

        if (x != ex[slot] || z != ez[slot]) {
            ex[slot] = x;
            ez[slot] = z;
            eMoved[slot] = true;
        }
        if (ncx != ecx[slot] || ncy != ecy[slot] || ncz != ecz[slot]) {
            if (ncx != ecx[slot] || ncz != ecz[slot]) {
                eChunkChanged[slot] = true;
            }
            ecx[slot] = ncx;
            ecy[slot] = ncy;
            ecz[slot] = ncz;
            eSectionChanged[slot] = true;
        }
        if (effectiveRange != eEffRange[slot]) {
            eEffRange[slot] = effectiveRange;
            eRangeSq[slot] = (double) effectiveRange * (double) effectiveRange;
            byte newTier = (byte) tierForRange(effectiveRange);
            if (newTier != eTier[slot]) {
                eTier[slot] = newTier;
                eChunkChanged[slot] = true;
            }
            eMoved[slot] = true;
        }
        if (spectatorOnly != eSpectatorOnly[slot]) {
            eSpectatorOnly[slot] = spectatorOnly;
            eMoved[slot] = true;
        }
        if (forceRecheck) {
            eMoved[slot] = true;
        }
    }

    public void syncExternalSeen(int slot, int pid, boolean present) {
        if (slot < 0 || slot >= entityCount || !eAlive[slot] || pid < 0) return;
        int w = pid >>> 6;
        if (w >= stride) return;
        long bit = 1L << (pid & 63);
        int idx = slot * stride + w;
        boolean was = (seenBits[idx] & bit) != 0L;
        if (present && !was) {
            seenBits[idx] |= bit;
            eSeenCount[slot]++;
        } else if (!present && was) {
            seenBits[idx] &= ~bit;
            eSeenCount[slot]--;
        }
    }

    public void updateSingleEntity(int slot, Host host) {
        if (slot < 0 || slot >= entityCount || !eAlive[slot]) return;
        processEntity(slot, pendingTickId, host, true);
    }

    public void updateSinglePlayer(int pid, Host host) {
        if (pid < 0 || pid >= playerHighWater || !pActive[pid]) return;
        int w = pid >>> 6;
        long bit = 1L << (pid & 63);
        double pxi = px[pid];
        double pzi = pz[pid];
        int vd = pvd[pid];
        double vdBlocksSq = (double) (vd * 16) * (double) (vd * 16);
        boolean viewerIsSpec = (spectatorMask[w] & bit) != 0L;
        int s = stride;
        int limit = entityCount;
        inTick = true;
        try {
            for (int i = 0; i < limit; i++) {
                if (!eAlive[i] || eSelfPid[i] == pid) continue;
                BitNearbyArena arena = arenaForTier(eTier[i]);
                BitChunk ch = arena.chunks[eChunkId[i]];
                boolean inMask = (w < ch.mask.length) && ((ch.mask[w] & bit) != 0L);
                int idx = i * s + w;
                boolean was = (seenBits[idx] & bit) != 0L;
                if (!inMask) {
                    if (was) {
                        seenBits[idx] &= ~bit;
                        eSeenCount[i]--;
                        host.onDespawn(i, pid);
                    }
                    continue;
                }
                boolean vis = evaluateVisibility(i, pid, pxi, pzi, vdBlocksSq, viewerIsSpec, host);
                if (vis != was) {
                    if (vis) {
                        seenBits[idx] |= bit;
                        eSeenCount[i]++;
                        host.onSpawn(i, pid);
                    } else {
                        seenBits[idx] &= ~bit;
                        eSeenCount[i]--;
                        host.onDespawn(i, pid);
                    }
                }
            }
        } finally {
            inTick = false;
            compactDeferred(host);
        }
    }

    public void tick(Host host) {
        final int tickId = this.pendingTickId;

        // 1. Incrementally update 3-tier AreaMaps for players whose chunk or viewDistance changed
        if (anyPlayerChunkChanged) {
            anyPlayerChunkChanged = false;
            for (int pid = 0; pid < playerHighWater; pid++) {
                if (!pActive[pid] || !pChunkOrVdChanged[pid]) continue;
                pChunkOrVdChanged[pid] = false;
                int cx = pcx[pid];
                int cz = pcz[pid];
                int vd = pvd[pid];
                pArea0[pid].update(pid, cx, cz, Math.min(TIER0_CHUNK_RADIUS, vd + 1), arena0, tickId, activeWords);
                pArea1[pid].update(pid, cx, cz, Math.min(TIER1_CHUNK_RADIUS, vd + 1), arena1, tickId, activeWords);
                pArea2[pid].update(pid, cx, cz, vd + 1, arena2, tickId, activeWords);
            }
        }

        // 2. Dense SoA visibility sweep
        inTick = true;
        try {
            int limit = entityCount;
            for (int i = 0; i < limit; i++) {
                if (!eAlive[i]) continue;
                processEntity(i, tickId, host, false);
            }
        } finally {
            inTick = false;
            compactDeferred(host);
            Arrays.fill(movedPlayerMask, 0, activeWords, 0L);
            anyPlayerMoved = false;
            this.pendingTickId = (tickId == Integer.MAX_VALUE) ? 2 : tickId + 1;
        }
    }

    private void processEntity(int i, int tickId, Host host, boolean forceAllMask) {
        BitNearbyArena arena = arenaForTier(eTier[i]);
        boolean moved = eMoved[i] || forceAllMask;
        boolean cChanged = eChunkChanged[i];
        eMoved[i] = false;
        eChunkChanged[i] = false;

        int cid;
        if (cChanged) {
            cid = arena.getOrCreate(chunkKey(ecx[i], ecz[i]), activeWords);
            eChunkId[i] = cid;
        } else {
            cid = eChunkId[i];
        }

        BitChunk ch = arena.chunks[cid];
        int s = stride;
        int words = activeWords;
        int baseIdx = i * s;

        if (ch.playerCount == 0) {
            if (eSeenCount[i] != 0) {
                for (int w = 0; w < words; w++) {
                    long rem = seenBits[baseIdx + w];
                    if (rem == 0L) continue;
                    seenBits[baseIdx + w] = 0L;
                    int pBase = w << 6;
                    while (rem != 0L) {
                        int bitIdx = Long.numberOfTrailingZeros(rem);
                        rem &= rem - 1L;
                        eSeenCount[i]--;
                        host.onDespawn(i, pBase + bitIdx);
                    }
                }
            }
            eLastUpd[i] = 0L;
            return;
        }

        long[] chMask = ch.mask;
        int chMaskLen = chMask.length;
        boolean updChanged = cChanged || (eLastUpd[i] != ch.updateCount);
        if (updChanged) {
            eLastUpd[i] = ch.updateCount;
            if (eSeenCount[i] != 0) {
                for (int w = 0; w < words; w++) {
                    long cm = (w < chMaskLen) ? chMask[w] : 0L;
                    long seenW = seenBits[baseIdx + w];
                    long removed = seenW & ~cm;
                    if (removed != 0L) {
                        seenBits[baseIdx + w] = seenW & cm;
                        int pBase = w << 6;
                        while (removed != 0L) {
                            int bitIdx = Long.numberOfTrailingZeros(removed);
                            removed &= removed - 1L;
                            eSeenCount[i]--;
                            host.onDespawn(i, pBase + bitIdx);
                        }
                    }
                }
            }
        }

        if (!moved && !updChanged && !anyPlayerMoved) {
            return;
        }

        double exi = ex[i];
        double ezi = ez[i];
        double rsq = eRangeSq[i];
        int ecxi = ecx[i];
        int eczi = ecz[i];
        int selfPid = eSelfPid[i];
        int selfWord = (selfPid >= 0) ? (selfPid >>> 6) : -1;
        long selfBit = (selfPid >= 0) ? (1L << (selfPid & 63)) : 0L;
        boolean specOnly = eSpectatorOnly[i];
        boolean customBroadcast = eCustomBroadcast[i];
        boolean newlyAdded = (ch.addedTickId == tickId);
        long[] chAdded = ch.addedThisTick;

        for (int w = 0; w < words; w++) {
            long cm = (w < chMaskLen) ? chMask[w] : 0L;
            if (cm == 0L) continue;

            long m;
            if (moved || cChanged) {
                m = cm;
            } else {
                m = cm & movedPlayerMask[w];
                if (newlyAdded) {
                    m |= (cm & chAdded[w]);
                }
            }
            if (w == selfWord) {
                m &= ~selfBit;
            }
            if (m == 0L) continue;

            long sWord = seenBits[baseIdx + w];
            if (specOnly) {
                // Non-spectators can never see a spectator entity: fast-despawn any previously seeing non-spectators
                long specM = spectatorMask[w];
                long dropNonSpec = sWord & ~specM & m;
                if (dropNonSpec != 0L) {
                    sWord &= ~dropNonSpec;
                    seenBits[baseIdx + w] = sWord;
                    int pBase = w << 6;
                    while (dropNonSpec != 0L) {
                        int bitIdx = Long.numberOfTrailingZeros(dropNonSpec);
                        dropNonSpec &= dropNonSpec - 1L;
                        eSeenCount[i]--;
                        host.onDespawn(i, pBase + bitIdx);
                    }
                }
                m &= specM;
                if (m == 0L) continue;
            }

            int pBase = w << 6;
            while (m != 0L) {
                int bitIdx = Long.numberOfTrailingZeros(m);
                long bit = 1L << bitIdx;
                m &= m - 1L;
                int pid = pBase + bitIdx;
                if (!pActive[pid]) continue;

                double dx = px[pid] - exi;
                double dz = pz[pid] - ezi;
                double vdBlocks = (double) (pvd[pid] * 16);
                double vdSq = vdBlocks * vdBlocks;
                double effRsq = Math.min(rsq, vdSq);
                boolean vis = (dx * dx + dz * dz) <= effRsq
                    && (!customBroadcast || host.broadcastToPlayer(i, pid))
                    && host.isChunkTracked(pid, ecxi, eczi);

                boolean was = (sWord & bit) != 0L;
                if (vis != was) {
                    if (vis) {
                        sWord |= bit;
                        seenBits[baseIdx + w] = sWord;
                        eSeenCount[i]++;
                        host.onSpawn(i, pid);
                    } else {
                        sWord &= ~bit;
                        seenBits[baseIdx + w] = sWord;
                        eSeenCount[i]--;
                        host.onDespawn(i, pid);
                    }
                }
            }
        }
    }

    private boolean evaluateVisibility(int i, int pid, double pxi, double pzi, double vdBlocksSq,
                                       boolean viewerIsSpec, Host host) {
        if (eSpectatorOnly[i] && !viewerIsSpec) return false;
        double dx = pxi - ex[i];
        double dz = pzi - ez[i];
        double effRsq = Math.min(eRangeSq[i], vdBlocksSq);
        if (dx * dx + dz * dz > effRsq) return false;
        if (eCustomBroadcast[i] && !host.broadcastToPlayer(i, pid)) return false;
        return host.isChunkTracked(pid, ecx[i], ecz[i]);
    }

    private void compactDeferred(Host host) {
        if (deferredDeadCount == 0) return;
        // Sort descending so swap-remove from tail never invalidates remaining dead indices
        Arrays.sort(deferredDead, 0, deferredDeadCount);
        int prev = -1;
        for (int k = deferredDeadCount - 1; k >= 0; k--) {
            int slot = deferredDead[k];
            if (slot == prev || slot >= entityCount || eAlive[slot]) continue;
            prev = slot;
            swapRemove(slot, host);
        }
        deferredDeadCount = 0;
    }

    private void swapRemove(int slot, Host host) {
        int last = --entityCount;
        if (slot != last) {
            ex[slot] = ex[last];
            ez[slot] = ez[last];
            ecx[slot] = ecx[last];
            ecy[slot] = ecy[last];
            ecz[slot] = ecz[last];
            eEffRange[slot] = eEffRange[last];
            eRangeSq[slot] = eRangeSq[last];
            eTier[slot] = eTier[last];
            eChunkId[slot] = eChunkId[last];
            eLastUpd[slot] = eLastUpd[last];
            eSelfPid[slot] = eSelfPid[last];
            eSeenCount[slot] = eSeenCount[last];
            eMoved[slot] = eMoved[last];
            eChunkChanged[slot] = eChunkChanged[last];
            eSectionChanged[slot] = eSectionChanged[last];
            eCustomBroadcast[slot] = eCustomBroadcast[last];
            eSpectatorOnly[slot] = eSpectatorOnly[last];
            eAlive[slot] = eAlive[last];
            System.arraycopy(seenBits, last * stride, seenBits, slot * stride, stride);
            int movedPid = eSelfPid[slot];
            if (movedPid >= 0 && movedPid < playerHighWater && pEntitySlot[movedPid] == last) {
                pEntitySlot[movedPid] = slot;
            }
            if (host != null) host.onSlotMoved(last, slot);
        }
        eAlive[last] = false;
        eSelfPid[last] = -1;
        eSeenCount[last] = 0;
        Arrays.fill(seenBits, last * stride, (last + 1) * stride, 0L);
    }

    private BitNearbyArena arenaForTier(int tier) {
        return switch (tier) {
            case 0 -> arena0;
            case 1 -> arena1;
            default -> arena2;
        };
    }

    private void recomputeActiveWords() {
        int w = stride;
        while (w > 1 && activePlayerMask[w - 1] == 0L) {
            w--;
        }
        activeWords = w;
    }

    private void ensurePlayerCap(int needed) {
        if (needed <= playerCap) return;
        int next = Math.max(needed, playerCap << 1);
        px = Arrays.copyOf(px, next);
        pz = Arrays.copyOf(pz, next);
        pcx = Arrays.copyOf(pcx, next);
        pcz = Arrays.copyOf(pcz, next);
        pvd = Arrays.copyOf(pvd, next);
        int oldCap = playerCap;
        pEntitySlot = Arrays.copyOf(pEntitySlot, next);
        Arrays.fill(pEntitySlot, oldCap, next, -1);
        pActive = Arrays.copyOf(pActive, next);
        pChunkOrVdChanged = Arrays.copyOf(pChunkOrVdChanged, next);
        pArea0 = Arrays.copyOf(pArea0, next);
        pArea1 = Arrays.copyOf(pArea1, next);
        pArea2 = Arrays.copyOf(pArea2, next);
        playerCap = next;
    }

    private void growStride(int neededWords) {
        int newStride = Math.max(neededWords, stride << 1);
        int oldStride = stride;
        long[] newSeen = new long[entityCap * newStride];
        for (int i = 0; i < entityCount; i++) {
            System.arraycopy(seenBits, i * oldStride, newSeen, i * newStride, oldStride);
        }
        seenBits = newSeen;
        activePlayerMask = Arrays.copyOf(activePlayerMask, newStride);
        movedPlayerMask = Arrays.copyOf(movedPlayerMask, newStride);
        spectatorMask = Arrays.copyOf(spectatorMask, newStride);
        stride = newStride;
    }

    private void ensureEntityCap(int needed) {
        if (needed <= entityCap) return;
        int next = Math.max(needed, entityCap << 1);
        ex = Arrays.copyOf(ex, next);
        ez = Arrays.copyOf(ez, next);
        ecx = Arrays.copyOf(ecx, next);
        ecy = Arrays.copyOf(ecy, next);
        ecz = Arrays.copyOf(ecz, next);
        eEffRange = Arrays.copyOf(eEffRange, next);
        eRangeSq = Arrays.copyOf(eRangeSq, next);
        eTier = Arrays.copyOf(eTier, next);
        eChunkId = Arrays.copyOf(eChunkId, next);
        eLastUpd = Arrays.copyOf(eLastUpd, next);
        eSelfPid = Arrays.copyOf(eSelfPid, next);
        eSeenCount = Arrays.copyOf(eSeenCount, next);
        eMoved = Arrays.copyOf(eMoved, next);
        eChunkChanged = Arrays.copyOf(eChunkChanged, next);
        eSectionChanged = Arrays.copyOf(eSectionChanged, next);
        eCustomBroadcast = Arrays.copyOf(eCustomBroadcast, next);
        eSpectatorOnly = Arrays.copyOf(eSpectatorOnly, next);
        eAlive = Arrays.copyOf(eAlive, next);
        seenBits = Arrays.copyOf(seenBits, next * stride);
        entityCap = next;
    }
}
