package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.GameEventCounterAccess;
//? if >=1.21.1 {
/*import net.minecraft.core.Holder;
*///? }
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.EuclideanGameEventListenerRegistry;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.GameEventListenerRegistry;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(EuclideanGameEventListenerRegistry.class)
public abstract class EuclideanGameEventRegistryMixin {
    @Shadow @Final private List<GameEventListener> listeners;
    @Shadow @Final private List<GameEventListener> listenersToAdd;
    @Shadow @Final private ServerLevel level;

    @Unique
    private boolean nephritis$countedActive;

    @Unique
    private void nephritis$syncActive() {
        boolean active = !this.listeners.isEmpty() || !this.listenersToAdd.isEmpty();
        if (active != this.nephritis$countedActive) {
            this.nephritis$countedActive = active;
            if (this.level instanceof GameEventCounterAccess acc) {
                acc.nephritis$addActiveListenerRegistry(active ? 1 : -1);
            }
        }
    }

    @Inject(method = "register", at = @At("TAIL"))
    private void nephritis$onRegister(GameEventListener listener, CallbackInfo ci) {
        nephritis$syncActive();
    }

    @Inject(method = "unregister", at = @At("TAIL"))
    private void nephritis$onUnregister(GameEventListener listener, CallbackInfo ci) {
        nephritis$syncActive();
    }

    @Inject(method = "visitInRangeListeners", at = @At("RETURN"))
    //? if >=1.21.1 {
    /*private void nephritis$onVisitReturn(Holder<GameEvent> event, Vec3 pos, GameEvent.Context ctx, GameEventListenerRegistry.ListenerVisitor visitor, CallbackInfoReturnable<Boolean> cir) {
    *///? } else {
    private void nephritis$onVisitReturn(GameEvent event, Vec3 pos, GameEvent.Context ctx, GameEventListenerRegistry.ListenerVisitor visitor, CallbackInfoReturnable<Boolean> cir) {
    //? }
        nephritis$syncActive();
    }
}
