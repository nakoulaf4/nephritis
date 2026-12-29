package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.GameEventCounterAccess;
//? if >=1.21.1 {
/*import net.minecraft.core.Holder;
*///? }
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventDispatcher;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameEventDispatcher.class)
public abstract class GameEventDispatcherMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "post", at = @At("HEAD"), cancellable = true)
    //? if >=1.21.1 {
    /*private void nephritis$skipWhenNoListeners(Holder<GameEvent> event, Vec3 pos, GameEvent.Context ctx, CallbackInfo ci) {
    *///? } else {
    private void nephritis$skipWhenNoListeners(GameEvent event, Vec3 pos, GameEvent.Context ctx, CallbackInfo ci) {
    //? }
        if (this.level instanceof GameEventCounterAccess acc && acc.nephritis$activeListenerRegistries() <= 0) {
            ci.cancel();
        }
    }
}
