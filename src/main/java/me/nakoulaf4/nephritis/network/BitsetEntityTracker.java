package me.nakoulaf4.nephritis.network;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

/**
 * Per-ChunkMap Minecraft adapter around BitsetTrackerCore.
 * Replaces vanilla O(E * P) scans in ChunkMap.move(), ChunkMap.tick(),
 * addEntity(ServerPlayer), and removeEntity(ServerPlayer) while preserving
 * 100% vanilla visibility semantics across Minecraft 1.20.1 through 26.1.2.
 */
public final class BitsetEntityTracker implements BitsetTrackerCore.Host {
    private static final Logger LOGGER = LoggerFactory.getLogger("NephritisTracker");
    private static final boolean VERIFY_ORACLE = Boolean.getBoolean("nephritis.network.verifyTracking");

    public interface TrackedHandle {
        Entity nephritis$entity();
        int nephritis$baseRange();
        int nephritis$effectiveRange();
        int nephritis$scaledRange(int base);
        SectionPos nephritis$lastSectionPos();
        void nephritis$setLastSectionPos(SectionPos pos);
        int nephritis$slot();
        void nephritis$setSlot(int slot);
        void nephritis$attach(BitsetEntityTracker tracker);
        boolean nephritis$addViewer(ServerPlayer player);
        boolean nephritis$removeViewer(ServerPlayer player);
        boolean nephritis$isSeenBy(ServerPlayer player);
        boolean nephritis$canSkipSendChanges();
        void nephritis$sendChanges();
    }

    public interface ChunkMapBridge {
        ServerLevel nephritis$level();
        int nephritis$playerViewDistance(ServerPlayer player);
        boolean nephritis$isChunkTracked(ServerPlayer player, int cx, int cz);
        boolean nephritis$inEntityTickingRange(long chunkKey);
        void nephritis$onChunkSent(ServerPlayer player, int cx, int cz);
        void nephritis$onChunkDropped(ServerPlayer player, int cx, int cz);
        void nephritis$syncExternalSeen(TrackedHandle handle, ServerPlayer player, boolean present);
    }

    private static final ClassValue<Boolean> VANILLA_ENTITY_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    public static boolean isVanillaEntityClass(Class<?> type) {
        return VANILLA_ENTITY_CLASS.get(type);
    }

    // True iff the entity class overrides Entity.broadcastToPlayer(ServerPlayer).
    private static final ClassValue<Boolean> OVERRIDES_BROADCAST = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (ServerPlayer.class.isAssignableFrom(type)) return Boolean.TRUE;
            if (!type.getName().startsWith("net.minecraft.")) {
                return checkOverride(type);
            }
            return checkOverride(type);
        }

        private Boolean checkOverride(Class<?> type) {
            for (Class<?> c = type; c != null && c != Entity.class; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == ServerPlayer.class
                        && m.getReturnType() == boolean.class) {
                        // Matches both Mojang (broadcastToPlayer) and obfuscated/intermediary names
                        String n = m.getName();
                        if (n.equals("broadcastToPlayer") || n.equals("method_18725") || n.equals("m_6459_") || n.equals("a")) {
                            return Boolean.TRUE;
                        }
                    }
                }
            }
            return Boolean.FALSE;
        }
    };

    private final ChunkMapBridge map;
    private final BitsetTrackerCore core = new BitsetTrackerCore();

    private final Reference2IntOpenHashMap<ServerPlayer> playerToPid = new Reference2IntOpenHashMap<>();
    private ServerPlayer[] pidToPlayer = new ServerPlayer[64];
    private boolean[] pidWasCustomCamera = new boolean[64];

    private TrackedHandle[] slotToTracked = new TrackedHandle[256];
    private Entity[] slotToEntity = new Entity[256];
    private boolean[] slotIsPlayer = new boolean[256];
    private boolean[] slotIsModdedBroadcast = new boolean[256];
    private boolean[] slotVanillaClass = new boolean[256];
    private boolean[] slotHadPassengers = new boolean[256];
    @SuppressWarnings("unchecked")
    private List<Entity>[] slotLastPassengers = new List[256];
    private int[] slotCachedRange = new int[256];
    private int lastScaledThousand = -1;
    private boolean playersWereEmpty;
    private boolean externalCallbackActive;
    private long oracleTickCounter;
    private long oracleMismatches;

    public BitsetEntityTracker(ChunkMapBridge map) {
        this.map = map;
        this.playerToPid.defaultReturnValue(-1);
    }

    public int playerCount() {
        return core.playerCount();
    }

    public int entityCount() {
        return core.entityCount();
    }

    public TrackedHandle[] trackedHandles() {
        return slotToTracked;
    }

    public boolean isExternalCallbackActive() {
        return externalCallbackActive;
    }

    public int ensurePlayer(ServerPlayer player) {
        int pid = playerToPid.getInt(player);
        if (pid >= 0) return pid;
        int vd = map.nephritis$playerViewDistance(player);
        pid = core.addPlayer(player.getX(), player.getZ(), vd, player.isSpectator());
        if (pid >= pidToPlayer.length) {
            int next = Math.max(pid + 1, pidToPlayer.length << 1);
            pidToPlayer = Arrays.copyOf(pidToPlayer, next);
            pidWasCustomCamera = Arrays.copyOf(pidWasCustomCamera, next);
        }
        pidToPlayer[pid] = player;
        pidWasCustomCamera[pid] = player.getCamera() != player;
        playerToPid.put(player, pid);
        return pid;
    }

    public void onAddEntity(TrackedHandle handle) {
        Entity entity = handle.nephritis$entity();
        int selfPid = -1;
        boolean spectatorOnly = false;
        if (entity instanceof ServerPlayer sp) {
            selfPid = ensurePlayer(sp);
            spectatorOnly = sp.isSpectator();
        }
        boolean customBroadcast = OVERRIDES_BROADCAST.get(entity.getClass());
        boolean moddedBroadcast = customBroadcast && !(entity instanceof ServerPlayer);
        boolean vanillaClass = VANILLA_ENTITY_CLASS.get(entity.getClass());
        List<Entity> initPassengers = entity.getPassengers();
        boolean hasPassengers = !initPassengers.isEmpty();
        int effRange = (vanillaClass && !hasPassengers)
            ? handle.nephritis$scaledRange(handle.nephritis$baseRange())
            : handle.nephritis$effectiveRange();
        int slot = core.addEntity(
            entity.getX(), entity.getY(), entity.getZ(),
            effRange, selfPid, customBroadcast, spectatorOnly
        );
        if (slot >= slotToTracked.length) {
            int next = Math.max(slot + 1, slotToTracked.length << 1);
            slotToTracked = Arrays.copyOf(slotToTracked, next);
            slotToEntity = Arrays.copyOf(slotToEntity, next);
            slotIsPlayer = Arrays.copyOf(slotIsPlayer, next);
            slotIsModdedBroadcast = Arrays.copyOf(slotIsModdedBroadcast, next);
            slotVanillaClass = Arrays.copyOf(slotVanillaClass, next);
            slotHadPassengers = Arrays.copyOf(slotHadPassengers, next);
            slotLastPassengers = Arrays.copyOf(slotLastPassengers, next);
            slotCachedRange = Arrays.copyOf(slotCachedRange, next);
        }
        slotToTracked[slot] = handle;
        slotToEntity[slot] = entity;
        slotIsPlayer[slot] = selfPid >= 0;
        slotIsModdedBroadcast[slot] = moddedBroadcast;
        slotVanillaClass[slot] = vanillaClass;
        slotHadPassengers[slot] = hasPassengers;
        slotLastPassengers[slot] = hasPassengers ? initPassengers : null;
        slotCachedRange[slot] = effRange;
        handle.nephritis$setSlot(slot);

        // Immediately pair this entity with nearby players (vanilla addEntity contract)
        core.updateSingleEntity(slot, this);
        if (selfPid >= 0) {
            if (playersWereEmpty) {
                playersWereEmpty = false;
                refreshAllEntityInputs(false);
            }
            // Immediately pair existing nearby entities with this joining player
            core.updateSinglePlayer(selfPid, this);
        }
    }

    public void onRemovePlayer(ServerPlayer player) {
        int pid = playerToPid.removeInt(player);
        if (pid < 0) return;
        core.removePlayer(pid, this);
        if (pid < pidToPlayer.length) {
            pidToPlayer[pid] = null;
            pidWasCustomCamera[pid] = false;
        }
    }

    public void onRemoveEntity(TrackedHandle handle) {
        if (handle == null) return;
        int slot = handle.nephritis$slot();
        handle.nephritis$setSlot(-1);
        if (slot >= 0) {
            core.removeEntity(slot, this);
        }
    }

    public void onPlayerMove(ServerPlayer player) {
        int pid = playerToPid.getInt(player);
        if (pid >= 0) {
            core.markPlayerMoved(pid, player.getX(), player.getZ());
        }
    }

    public void onChunkSent(ServerPlayer player, int cx, int cz) {
        int pid = playerToPid.getInt(player);
        if (pid >= 0) {
            core.onPlayerChunkChanged(pid, cx, cz);
        }
    }

    public void onChunkDropped(ServerPlayer player, int cx, int cz) {
        int pid = playerToPid.getInt(player);
        if (pid >= 0) {
            core.onPlayerChunkChanged(pid, cx, cz);
        }
    }

    public void syncExternalSeen(TrackedHandle handle, ServerPlayer player, boolean present) {
        if (externalCallbackActive || handle == null || player == null) return;
        int slot = handle.nephritis$slot();
        int pid = playerToPid.getInt(player);
        if (slot >= 0 && pid >= 0) {
            core.syncExternalSeen(slot, pid, present);
        }
    }

    /**
     * Execute one BitsetSoA visibility pass for the dimension.
     * Caller then iterates entityMap.values() once for serverEntity.sendChanges()
     * in exact vanilla order without any O(E * P) updatePlayers scans.
     */
    public boolean tick() {
        ServerLevel level = map.nephritis$level();
        List<ServerPlayer> players = level.players();
        int pCount = players.size();
        if (pCount == 0 && core.playerCount() == 0) {
            playersWereEmpty = true;
            return false;
        }
        int scaledThousand = level.getServer().getScaledTrackingDistance(1000);
        boolean scaleChanged = (lastScaledThousand >= 0 && scaledThousand != lastScaledThousand);
        lastScaledThousand = scaledThousand;

        // 1. Refresh player positions, view distances, spectator & camera states (O(P))
        if (playersWereEmpty) {
            playersWereEmpty = false;
        }
        for (int i = 0; i < pCount; i++) {
            ServerPlayer sp = players.get(i);
            int pid = playerToPid.getInt(sp);
            if (pid < 0) continue;
            int vd = map.nephritis$playerViewDistance(sp);
            boolean spec = sp.isSpectator();
            core.updatePlayerInput(pid, sp.getX(), sp.getZ(), vd, spec);
            boolean customCam = (sp.getCamera() != sp);
            if (customCam || pidWasCustomCamera[pid]) {
                pidWasCustomCamera[pid] = customCam;
                int ownSlot = core.playerEntitySlot(pid);
                if (ownSlot >= 0 && ownSlot < slotToTracked.length && slotToTracked[ownSlot] != null) {
                    core.updateEntityInput(
                        ownSlot, sp.getX(), sp.getY(), sp.getZ(),
                        computeEffectiveRange(slotToTracked[ownSlot], sp), spec, true
                    );
                }
            }
        }

        // 2. Refresh entity positions, section changes, effective range & tier (dense O(E))
        refreshAllEntityInputs(scaleChanged);

        // 3. Run BitsetSoA 3-Tier visibility sweep (AND-NOT despawns + TZCNT dirty candidates)
        core.tick(this);
        NetworkMetrics.recordBitsetTick();

        if (VERIFY_ORACLE && (++oracleTickCounter % 20 == 0)) {
            verifyOracle(players);
        }
        return true;
    }

    private void refreshAllEntityInputs(boolean scaleChanged) {
        final int eCount = core.entityCount();
        final Entity[] entities = this.slotToEntity;
        final TrackedHandle[] handles = this.slotToTracked;
        final boolean[] vanillaArr = this.slotVanillaClass;
        final boolean[] hadPassArr = this.slotHadPassengers;
        final List<Entity>[] lastPassArr = this.slotLastPassengers;
        final int[] cachedRangeArr = this.slotCachedRange;
        final boolean[] isPlayerArr = this.slotIsPlayer;
        final boolean[] moddedBcArr = this.slotIsModdedBroadcast;
        for (int i = 0; i < eCount; i++) {
            Entity e = entities[i];
            if (e == null) continue;
            int effRange;
            if (vanillaArr[i]) {
                List<Entity> pass = e.getPassengers();
                if (pass.isEmpty()) {
                    if (!hadPassArr[i] && !scaleChanged) {
                        effRange = cachedRangeArr[i];
                    } else {
                        TrackedHandle handle = handles[i];
                        effRange = handle.nephritis$scaledRange(handle.nephritis$baseRange());
                        hadPassArr[i] = false;
                        lastPassArr[i] = null;
                        cachedRangeArr[i] = effRange;
                    }
                } else if (hadPassArr[i] && !scaleChanged && pass == lastPassArr[i]
                           && pass.size() == 1 && pass.get(0).getPassengers().isEmpty()) {
                    effRange = cachedRangeArr[i];
                } else {
                    effRange = handles[i].nephritis$effectiveRange();
                    hadPassArr[i] = true;
                    lastPassArr[i] = pass;
                    cachedRangeArr[i] = effRange;
                }
            } else {
                effRange = handles[i].nephritis$effectiveRange();
                cachedRangeArr[i] = effRange;
            }
            boolean specOnly = isPlayerArr[i] && ((ServerPlayer) e).isSpectator();
            boolean forceRecheck = scaleChanged || moddedBcArr[i];
            core.updateEntityInput(i, e.getX(), e.getY(), e.getZ(), effRange, specOnly, forceRecheck);
        }
    }

    /**
     * Refresh SectionPos and return whether the entity's section changed on this tick,
     * avoiding per-entity SectionPos allocation in ChunkMap.tick()'s sendChanges loop.
     */
    public boolean syncSectionAndCheckMoved(TrackedHandle handle) {
        int slot = handle.nephritis$slot();
        if (slot < 0) {
            SectionPos prev = handle.nephritis$lastSectionPos();
            SectionPos curr = SectionPos.of(handle.nephritis$entity());
            if (!curr.equals(prev)) {
                handle.nephritis$setLastSectionPos(curr);
                return true;
            }
            return false;
        }
        if (core.consumeSectionChanged(slot)) {
            handle.nephritis$setLastSectionPos(
                SectionPos.of(core.entityChunkX(slot), core.entitySectionY(slot), core.entityChunkZ(slot))
            );
            return true;
        }
        return false;
    }

    public long entityChunkKey(TrackedHandle handle) {
        int slot = handle.nephritis$slot();
        if (slot >= 0) {
            return BitsetTrackerCore.chunkKey(core.entityChunkX(slot), core.entityChunkZ(slot));
        }
        Entity e = handle.nephritis$entity();
        return BitsetTrackerCore.chunkKey(((int) Math.floor(e.getX())) >> 4, ((int) Math.floor(e.getZ())) >> 4);
    }

    private int computeEffectiveRange(TrackedHandle handle, Entity entity) {
        if (VANILLA_ENTITY_CLASS.get(entity.getClass()) && entity.getPassengers().isEmpty()) {
            return handle.nephritis$scaledRange(handle.nephritis$baseRange());
        }
        return handle.nephritis$effectiveRange();
    }

    // ---- BitsetTrackerCore.Host callbacks ----

    @Override
    public boolean isChunkTracked(int pid, int ecx, int ecz) {
        ServerPlayer sp = pidToPlayer[pid];
        return sp != null && map.nephritis$isChunkTracked(sp, ecx, ecz);
    }

    @Override
    public boolean broadcastToPlayer(int entitySlot, int pid) {
        TrackedHandle handle = slotToTracked[entitySlot];
        ServerPlayer sp = pidToPlayer[pid];
        return handle != null && sp != null && handle.nephritis$entity().broadcastToPlayer(sp);
    }

    @Override
    public void onSpawn(int entitySlot, int pid) {
        TrackedHandle handle = slotToTracked[entitySlot];
        ServerPlayer sp = pidToPlayer[pid];
        if (handle == null || sp == null) return;
        externalCallbackActive = true;
        try {
            if (handle.nephritis$addViewer(sp)) {
                NetworkMetrics.recordBitsetSpawn();
            }
        } finally {
            externalCallbackActive = false;
        }
    }

    @Override
    public void onDespawn(int entitySlot, int pid) {
        TrackedHandle handle = slotToTracked[entitySlot];
        ServerPlayer sp = pidToPlayer[pid];
        if (handle == null || sp == null) return;
        externalCallbackActive = true;
        try {
            if (handle.nephritis$removeViewer(sp)) {
                NetworkMetrics.recordBitsetDespawn();
            }
        } finally {
            externalCallbackActive = false;
        }
    }

    @Override
    public void onSlotMoved(int oldSlot, int newSlot) {
        TrackedHandle moved = slotToTracked[oldSlot];
        slotToTracked[newSlot] = moved;
        slotToEntity[newSlot] = slotToEntity[oldSlot];
        slotIsPlayer[newSlot] = slotIsPlayer[oldSlot];
        slotIsModdedBroadcast[newSlot] = slotIsModdedBroadcast[oldSlot];
        slotVanillaClass[newSlot] = slotVanillaClass[oldSlot];
        slotHadPassengers[newSlot] = slotHadPassengers[oldSlot];
        slotLastPassengers[newSlot] = slotLastPassengers[oldSlot];
        slotCachedRange[newSlot] = slotCachedRange[oldSlot];
        slotToTracked[oldSlot] = null;
        slotToEntity[oldSlot] = null;
        slotIsPlayer[oldSlot] = false;
        slotIsModdedBroadcast[oldSlot] = false;
        slotVanillaClass[oldSlot] = false;
        slotHadPassengers[oldSlot] = false;
        slotLastPassengers[oldSlot] = null;
        slotCachedRange[oldSlot] = 0;
        if (moved != null) {
            moved.nephritis$setSlot(newSlot);
        }
    }

    // ---- Optional live diagnostic oracle (-Dnephritis.network.verifyTracking=true) ----

    private void verifyOracle(List<ServerPlayer> players) {
        int eCount = core.entityCount();
        int pCount = players.size();
        long tickMismatches = 0;
        for (int i = 0; i < eCount; i++) {
            TrackedHandle h = slotToTracked[i];
            if (h == null) continue;
            Entity e = h.nephritis$entity();
            int eff = h.nephritis$effectiveRange();
            int ecx = ((int) Math.floor(e.getX())) >> 4;
            int ecz = ((int) Math.floor(e.getZ())) >> 4;
            for (int p = 0; p < pCount; p++) {
                ServerPlayer sp = players.get(p);
                if (sp == e) continue;
                int vd = map.nephritis$playerViewDistance(sp);
                double d = Math.min(eff, vd * 16);
                double dx = sp.getX() - e.getX();
                double dz = sp.getZ() - e.getZ();
                boolean expected = (dx * dx + dz * dz) <= d * d
                    && e.broadcastToPlayer(sp)
                    && map.nephritis$isChunkTracked(sp, ecx, ecz);
                boolean actual = h.nephritis$isSeenBy(sp);
                if (expected != actual) {
                    tickMismatches++;
                    if (oracleMismatches + tickMismatches <= 10) {
                        LOGGER.warn("BitsetTracker oracle mismatch: entity={} ({},{}) player={} ({},{}) expected={} actual={} vd={} eff={}",
                            e.getType(), e.getX(), e.getZ(), sp.getScoreboardName(),
                            sp.getX(), sp.getZ(), expected, actual, vd, eff);
                    }
                }
            }
        }
        oracleMismatches += tickMismatches;
        if (tickMismatches == 0 && oracleTickCounter % 200 == 0) {
            LOGGER.debug("BitsetTracker oracle OK: entities={} players={} totalMismatches={}",
                eCount, pCount, oracleMismatches);
        }
    }
}
