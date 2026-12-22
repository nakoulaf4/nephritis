package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.BitsetEntityTracker;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackingMixin implements BitsetEntityTracker.TrackedHandle {
    @Shadow @Final private ServerEntity serverEntity;
    @Shadow @Final private Entity entity;
    @Shadow @Final private int range;
    @Shadow private SectionPos lastSectionPos;
    @Shadow @Final private Set<ServerPlayerConnection> seenBy;
    @Shadow protected abstract int scaledRange(int base);
    @Shadow protected abstract int getEffectiveRange();

    @Unique private int nephritis$slot = -1;
    @Unique private BitsetEntityTracker nephritis$tracker;

    @Override public Entity nephritis$entity() { return entity; }
    @Override public int nephritis$baseRange() { return range; }
    @Override public int nephritis$effectiveRange() { return getEffectiveRange(); }
    @Override public int nephritis$scaledRange(int base) { return scaledRange(base); }
    @Override public SectionPos nephritis$lastSectionPos() { return lastSectionPos; }
    @Override public void nephritis$setLastSectionPos(SectionPos pos) { this.lastSectionPos = pos; }
    @Override public int nephritis$slot() { return nephritis$slot; }
    @Override public void nephritis$setSlot(int slot) { this.nephritis$slot = slot; }
    @Override public void nephritis$attach(BitsetEntityTracker tracker) { this.nephritis$tracker = tracker; }

    @Override public boolean nephritis$addViewer(ServerPlayer player) {
        if (this.seenBy.add(player.connection)) {
            this.serverEntity.addPairing(player);
            return true;
        }
        return false;
    }

    @Override public boolean nephritis$removeViewer(ServerPlayer player) {
        if (this.seenBy.remove(player.connection)) {
            this.serverEntity.removePairing(player);
            return true;
        }
        return false;
    }

    @Override public boolean nephritis$isSeenBy(ServerPlayer player) {
        return this.seenBy.contains(player.connection);
    }

    @Override public void nephritis$sendChanges() {
        this.serverEntity.sendChanges();
    }

    // Avoid constructing a recursive passenger stream just to find an empty maximum.
    @Inject(method = "getEffectiveRange", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$noPassengers(CallbackInfoReturnable<Integer> cir) {
        if (entity.getClass().getName().startsWith("net.minecraft.") && entity.getPassengers().isEmpty()) {
            cir.setReturnValue(scaledRange(range));
        }
    }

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
