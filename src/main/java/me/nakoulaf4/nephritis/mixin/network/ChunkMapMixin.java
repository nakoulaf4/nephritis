package me.nakoulaf4.nephritis.mixin.network;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectLists;
import me.nakoulaf4.nephritis.network.BitsetEntityTracker;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.List;

@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin implements BitsetEntityTracker.ChunkMapBridge {
    @Shadow @Final ServerLevel level;
    @Shadow @Final private Int2ObjectMap<?> entityMap;
    @Shadow @Final private PlayerMap playerMap;
    @Shadow public abstract DistanceManager getDistanceManager();

    //? if >=1.21 {
    /*@Shadow abstract void updateChunkTracking(ServerPlayer player);
    @Shadow abstract int getPlayerViewDistance(ServerPlayer player);
    @Shadow abstract boolean isChunkTracked(ServerPlayer player, int cx, int cz);
    *///? } else {
    @Shadow int viewDistance;
    //? }

    @Unique private BitsetEntityTracker nephritis$tracker;

    @Unique
    private BitsetEntityTracker nephritis$tracker() {
        BitsetEntityTracker t = this.nephritis$tracker;
        if (t == null) {
            t = new BitsetEntityTracker(this);
            this.nephritis$tracker = t;
        }
        return t;
    }

    @Override public ServerLevel nephritis$level() { return this.level; }

    @Override public int nephritis$playerViewDistance(ServerPlayer player) {
        //? if >=1.21 {
        /*return this.getPlayerViewDistance(player);
        *///? } else {
        return this.viewDistance;
        //? }
    }

    @Override public boolean nephritis$isChunkTracked(ServerPlayer player, int cx, int cz) {
        //? if >=1.21 {
        /*return this.isChunkTracked(player, cx, cz);
        *///? } else {
        return true;
        //? }
    }

    @Override public boolean nephritis$inEntityTickingRange(long chunkKey) {
        return this.getDistanceManager().inEntityTickingRange(chunkKey);
    }

    @Override public void nephritis$onChunkSent(ServerPlayer player, int cx, int cz) {
        BitsetEntityTracker t = this.nephritis$tracker;
        if (t != null) t.onChunkSent(player, cx, cz);
    }

    @Override public void nephritis$onChunkDropped(ServerPlayer player, int cx, int cz) {
        BitsetEntityTracker t = this.nephritis$tracker;
        if (t != null) t.onChunkDropped(player, cx, cz);
    }

    @Override public void nephritis$syncExternalSeen(BitsetEntityTracker.TrackedHandle handle, ServerPlayer player, boolean present) {
        BitsetEntityTracker t = this.nephritis$tracker;
        if (t != null) t.syncExternalSeen(handle, player, present);
    }

    // Replace O(E) per-player move scan with O(1) dirty mark; BitsetEntityTracker.tick() updates incrementally.
    @Redirect(method = "move", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;"))
    private ObjectCollection<?> nephritis$skipMoveEntityScan(Int2ObjectMap<?> map, ServerPlayer player) {
        nephritis$tracker().onPlayerMove(player);
        return ObjectLists.emptyList();
    }

    // Skip O(P) and O(E) scans in addEntity; register & pair via BitsetEntityTracker at RETURN.
    @Redirect(method = "addEntity", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"))
    private List<ServerPlayer> nephritis$skipAddEntityPlayers(ServerLevel lvl) {
        return Collections.emptyList();
    }

    @Redirect(method = "addEntity", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;"))
    private ObjectCollection<?> nephritis$skipAddPlayerScan(Int2ObjectMap<?> map) {
        return ObjectLists.emptyList();
    }

    @Inject(method = "addEntity", at = @At("RETURN"), require = 0)
    private void nephritis$onAddEntity(Entity entity, CallbackInfo ci) {
        Object entry = this.entityMap.get(entity.getId());
        if (entry instanceof BitsetEntityTracker.TrackedHandle handle) {
            BitsetEntityTracker tracker = nephritis$tracker();
            handle.nephritis$attach(tracker);
            tracker.onAddEntity(handle);
        }
    }

    // Skip O(E) scan when removing a ServerPlayer; BitsetEntityTracker clears only entities that saw them.
    @Redirect(method = "removeEntity", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;"))
    private ObjectCollection<?> nephritis$skipRemovePlayerScan(Int2ObjectMap<?> map, Entity entity) {
        if (entity instanceof ServerPlayer sp) {
            nephritis$tracker().onRemovePlayer(sp);
        }
        return ObjectLists.emptyList();
    }

    @Redirect(method = "removeEntity", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;remove(I)Ljava/lang/Object;"))
    private Object nephritis$onRemoveEntity(Int2ObjectMap<?> map, int id) {
        Object removed = map.remove(id);
        if (removed instanceof BitsetEntityTracker.TrackedHandle handle) {
            nephritis$tracker().onRemoveEntity(handle);
        }
        return removed;
    }

    // Run BitsetSoA 3-Tier visibility sweep + single sendChanges() pass over dense tracked handles.
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$tickBitsetTracking(CallbackInfo ci) {
        //? if >=1.21 {
        /*for (ServerPlayer sp : this.playerMap.getAllPlayers()) {
            this.updateChunkTracking(sp);
        }
        *///? }
        BitsetEntityTracker tracker = nephritis$tracker();
        if (!tracker.tick()) {
            ci.cancel();
            return;
        }

        BitsetEntityTracker.TrackedHandle[] handles = tracker.trackedHandles();
        int count = tracker.entityCount();
        for (int i = 0; i < count; i++) {
            BitsetEntityTracker.TrackedHandle handle = handles[i];
            if (handle == null) continue;
            boolean movedSection = tracker.syncSectionAndCheckMoved(handle);
            if (handle.nephritis$canSkipSendChanges()) continue;
            if (movedSection
                //? if >=1.21.11 {
                /*|| handle.nephritis$entity().needsSync
                *///? }
                || this.nephritis$inEntityTickingRange(tracker.entityChunkKey(handle))) {
                handle.nephritis$sendChanges();
            }
        }
        ci.cancel();
    }
}
