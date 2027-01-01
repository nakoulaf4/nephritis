package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.soa.EntitySoAAccess;
import me.nakoulaf4.nephritis.soa.EntitySoAStore;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Entity.class, priority = 900)
public abstract class EntitySoAMixin implements EntitySoAAccess {
    @Unique
    private int nephritis$soaId = -1;

    @Unique
    private EntitySoAStore nephritis$soaStore;

    @Unique
    private int nephritis$soaWakeTick = -1;

    @Override
    public int nephritis$soaId() {
        return this.nephritis$soaId;
    }

    @Override
    public void nephritis$setSoaId(int id) {
        this.nephritis$soaId = id;
    }

    @Override
    public EntitySoAStore nephritis$soaStore() {
        return this.nephritis$soaStore;
    }

    @Override
    public void nephritis$setSoaStore(EntitySoAStore store) {
        this.nephritis$soaStore = store;
    }

    @Override
    public int nephritis$soaWakeTick() {
        return this.nephritis$soaWakeTick;
    }

    @Override
    public void nephritis$setSoaWakeTick(int tick) {
        this.nephritis$soaWakeTick = tick;
    }

    @Inject(method = "setBoundingBox(Lnet/minecraft/world/phys/AABB;)V", at = @At("TAIL"))
    private void nephritis$syncSoaBounds(AABB box, CallbackInfo ci) {
        EntitySoAStore store = this.nephritis$soaStore;
        if (store != null && store.isBatchActive()) {
            int id = this.nephritis$soaId;
            if (id >= 0) {
                store.onBoundsChanged(id, box);
            }
        }
    }
}
