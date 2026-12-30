package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.BitsetEntityTracker;
import me.nakoulaf4.nephritis.network.FastViewerSet;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackingMixin implements BitsetEntityTracker.TrackedHandle {
    @Shadow @Final private ServerEntity serverEntity;
    @Shadow @Final private Entity entity;
    @Shadow @Final private int range;
    @Shadow private SectionPos lastSectionPos;
    @Mutable @Shadow @Final private Set<ServerPlayerConnection> seenBy;
    @Shadow protected abstract int scaledRange(int base);
    @Shadow protected abstract int getEffectiveRange();

    @Unique private int nephritis$slot = -1;
    @Unique private BitsetEntityTracker nephritis$tracker;
    @Unique private boolean nephritis$hadPassengers;
    @Unique private byte nephritis$vanillaState;
    @Unique private FastViewerSet nephritis$fastSeen;

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void nephritis$installFastViewerSet(CallbackInfo ci) {
        FastViewerSet fast = new FastViewerSet();
        if (this.seenBy != null && !this.seenBy.isEmpty()) {
            fast.addAll(this.seenBy);
        }
        this.seenBy = fast;
        this.nephritis$fastSeen = fast;
    }

    @Unique
    private boolean nephritis$isVanillaClass() {
        byte s = this.nephritis$vanillaState;
        if (s != 0) return s == 2;
        boolean v = BitsetEntityTracker.isVanillaEntityClass(this.entity.getClass());
        this.nephritis$vanillaState = v ? (byte) 2 : (byte) 1;
        return v;
    }

    @Override public Entity nephritis$entity() { return entity; }
    @Override public int nephritis$baseRange() { return range; }
    @Override public int nephritis$effectiveRange() {
        if (nephritis$isVanillaClass()) {
            List<Entity> passengers = this.entity.getPassengers();
            if (passengers.isEmpty()) {
                return scaledRange(this.range);
            }
            return scaledRange(nephritis$maxPassengerRange(this.range, passengers));
        }
        return getEffectiveRange();
    }
    @Override public int nephritis$scaledRange(int base) { return scaledRange(base); }
    @Override public SectionPos nephritis$lastSectionPos() { return lastSectionPos; }
    @Override public void nephritis$setLastSectionPos(SectionPos pos) { this.lastSectionPos = pos; }
    @Override public int nephritis$slot() { return nephritis$slot; }
    @Override public void nephritis$setSlot(int slot) { this.nephritis$slot = slot; }
    @Override public void nephritis$attach(BitsetEntityTracker tracker) { this.nephritis$tracker = tracker; }

    @Override public boolean nephritis$addViewer(ServerPlayer player) {
        FastViewerSet fs = this.nephritis$fastSeen;
        boolean added = (fs != null && this.seenBy == fs)
            ? fs.add(player.connection)
            : this.seenBy.add(player.connection);
        if (added) {
            this.serverEntity.addPairing(player);
            return true;
        }
        return false;
    }

    @Override public boolean nephritis$removeViewer(ServerPlayer player) {
        FastViewerSet fs = this.nephritis$fastSeen;
        boolean removed = (fs != null && this.seenBy == fs)
            ? fs.remove(player.connection)
            : this.seenBy.remove(player.connection);
        if (removed) {
            this.serverEntity.removePairing(player);
            return true;
        }
        return false;
    }

    @Override public boolean nephritis$isSeenBy(ServerPlayer player) {
        FastViewerSet fs = this.nephritis$fastSeen;
        return (fs != null && this.seenBy == fs)
            ? fs.contains(player.connection)
            : this.seenBy.contains(player.connection);
    }

    @Override public boolean nephritis$canSkipSendChanges() {
        FastViewerSet fs = this.nephritis$fastSeen;
        boolean empty = (fs != null && this.seenBy == fs)
            ? fs.hasNoViewers()
            : this.seenBy.isEmpty();
        if (!empty || this.nephritis$hadPassengers
            || this.entity instanceof ServerPlayer || this.entity instanceof ItemFrame) {
            return false;
        }
        if (!this.entity.getPassengers().isEmpty()) {
            return false;
        }
        //? if >=1.21.11 {
        /*this.entity.needsSync = false;
        *///? } else {
        this.entity.hasImpulse = false;
        //? }
        return true;
    }

    @Override public void nephritis$sendChanges() {
        this.nephritis$hadPassengers = !this.entity.getPassengers().isEmpty();
        this.serverEntity.sendChanges();
    }

    // Avoid constructing a recursive passenger stream for effective tracking range.
    @Inject(method = "getEffectiveRange", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$noPassengers(CallbackInfoReturnable<Integer> cir) {
        List<Entity> passengers = this.entity.getPassengers();
        if (passengers.isEmpty()) {
            if (BitsetEntityTracker.isVanillaEntityClass(this.entity.getClass())) {
                cir.setReturnValue(scaledRange(range));
            }
            return;
        }
        if (BitsetEntityTracker.isVanillaEntityClass(this.entity.getClass())) {
            int max = nephritis$maxPassengerRange(this.range, passengers);
            cir.setReturnValue(scaledRange(max));
        }
    }

    @Unique
    private static int nephritis$maxPassengerRange(int max, List<Entity> passengers) {
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity passenger = passengers.get(i);
            int pr = passenger.getType().clientTrackingRange() * 16;
            if (pr > max) max = pr;
            List<Entity> nested = passenger.getPassengers();
            if (!nested.isEmpty()) {
                max = nephritis$maxPassengerRange(max, nested);
            }
        }
        return max;
    }

    //? if <=1.21.8 {
    @Inject(method = "broadcast", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$fastBroadcast(Packet<?> packet, CallbackInfo ci) {
        FastViewerSet fs = this.nephritis$fastSeen;
        if (fs != null && this.seenBy == fs) {
            fs.broadcast(packet);
            ci.cancel();
        }
    }
    //? }

    // Keep BitsetEntityTracker bitset synchronized if an external mod calls updatePlayer/removePlayer directly.
    @Inject(method = "updatePlayer", at = @At("RETURN"), require = 0)
    private void nephritis$syncExternalUpdate(ServerPlayer player, CallbackInfo ci) {
        BitsetEntityTracker tracker = this.nephritis$tracker;
        if (tracker != null && !tracker.isExternalCallbackActive() && player != null && player != this.entity) {
            tracker.syncExternalSeen(this, player, this.seenBy.contains(player.connection));
        }
    }

    @Inject(method = "removePlayer", at = @At("RETURN"), require = 0)
    private void nephritis$syncExternalRemove(ServerPlayer player, CallbackInfo ci) {
        BitsetEntityTracker tracker = this.nephritis$tracker;
        if (tracker != null && !tracker.isExternalCallbackActive() && player != null) {
            tracker.syncExternalSeen(this, player, false);
        }
    }
}
