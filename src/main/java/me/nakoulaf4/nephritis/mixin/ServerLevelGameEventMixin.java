package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import me.nakoulaf4.nephritis.soa.EntitySoAStore;
import me.nakoulaf4.nephritis.soa.ServerLevelSoAAccess;
import me.nakoulaf4.nephritis.world.GameEventCounterAccess;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

@Mixin(ServerLevel.class)
public abstract class ServerLevelGameEventMixin implements GameEventCounterAccess, ServerLevelSoAAccess {
    @Unique
    private final AtomicInteger nephritis$activeListenerRegistries = new AtomicInteger();

    @Unique
    private EntitySoAStore nephritis$soaStore;

    @Override
    public EntitySoAStore nephritis$getSoaStore() {
        return this.nephritis$soaStore;
    }

    @Override
    public void nephritis$setSoaStore(EntitySoAStore store) {
        this.nephritis$soaStore = store;
    }

    @Override
    public int nephritis$activeListenerRegistries() {
        return this.nephritis$activeListenerRegistries.get();
    }

    @Override
    public void nephritis$addActiveListenerRegistry(int delta) {
        this.nephritis$activeListenerRegistries.updateAndGet(cur -> Math.max(0, cur + delta));
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"))
    private void nephritis$beginTickClock(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        ServerTickClock.beginTick((ServerLevel) (Object) this);
    }

    @Inject(method = "tickTime()V", at = @At("RETURN"), require = 0)
    private void nephritis$refreshTickClock(CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        ServerTickClock.refreshTick(level);
        EntitySoAManager.preTick(level);
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("RETURN"))
    private void nephritis$endTickClock(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        EntitySoAManager.postTick(level);
        ServerTickClock.endTick(level);
    }
}
