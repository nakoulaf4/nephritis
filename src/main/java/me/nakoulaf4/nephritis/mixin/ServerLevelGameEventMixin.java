package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.GameEventCounterAccess;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.atomic.AtomicInteger;

@Mixin(ServerLevel.class)
public abstract class ServerLevelGameEventMixin implements GameEventCounterAccess {
    @Unique
    private final AtomicInteger nephritis$activeListenerRegistries = new AtomicInteger();

    @Override
    public int nephritis$activeListenerRegistries() {
        return this.nephritis$activeListenerRegistries.get();
    }

    @Override
    public void nephritis$addActiveListenerRegistry(int delta) {
        this.nephritis$activeListenerRegistries.updateAndGet(cur -> Math.max(0, cur + delta));
    }
}
