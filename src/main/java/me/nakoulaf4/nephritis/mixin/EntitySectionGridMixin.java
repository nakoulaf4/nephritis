package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.SectionSpatialGrid;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntitySection.class, priority = 800)
public abstract class EntitySectionGridMixin<T extends EntityAccess> {
    @Shadow @Final private ClassInstanceMultiMap<T> storage;

    @Unique
    private SectionSpatialGrid nephritis$grid;

    @Unique
    private boolean nephritis$ineligible;

    @Inject(method = "add(Lnet/minecraft/world/level/entity/EntityAccess;)V", at = @At("TAIL"))
    private void nephritis$gridAdd(T entity, CallbackInfo ci) {
        SectionSpatialGrid g = this.nephritis$grid;
        if (g != null) {
            if (SectionSpatialGrid.isEligibleEntity(entity)) {
                g.add((Entity) entity);
            } else {
                g.clearAll();
                this.nephritis$grid = null;
                this.nephritis$ineligible = true;
            }
        }
    }

    @Inject(method = "remove(Lnet/minecraft/world/level/entity/EntityAccess;)Z", at = @At("TAIL"))
    private void nephritis$gridRemove(T entity, CallbackInfoReturnable<Boolean> cir) {
        SectionSpatialGrid g = this.nephritis$grid;
        if (g != null && cir.getReturnValueZ()) {
            if (entity instanceof Entity e) {
                g.remove(e);
            }
            if (this.storage.isEmpty()) {
                g.clearAll();
                this.nephritis$grid = null;
            }
        }
    }

    @Unique
    private SectionSpatialGrid nephritis$ensureGrid() {
        SectionSpatialGrid g = this.nephritis$grid;
        if (g != null) return g;
        if (this.nephritis$ineligible) return null;
        int sz = this.storage.size();
        if (sz < SectionSpatialGrid.PROMOTE_THRESHOLD) return null;

        int minX = 0, minZ = 0;
        boolean foundOrigin = false;
        for (T item : this.storage) {
            if (!SectionSpatialGrid.isEligibleEntity(item)) {
                this.nephritis$ineligible = true;
                return null;
            }
            if (!foundOrigin) {
                Entity e = (Entity) item;
                minX = Mth.floor(e.getX()) & ~15;
                minZ = Mth.floor(e.getZ()) & ~15;
                foundOrigin = true;
            }
        }
        if (!foundOrigin) return null;

        SectionSpatialGrid created = new SectionSpatialGrid(minX, minZ, sz + 16);
        for (T item : this.storage) {
            created.add((Entity) item);
        }
        this.nephritis$grid = created;
        return created;
    }

    @Inject(
        method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastGetEntitiesRaw(
        AABB box,
        AbortableIterationConsumer<T> consumer,
        CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir
    ) {
        SectionSpatialGrid g = nephritis$ensureGrid();
        if (g != null) {
            AbortableIterationConsumer.Continuation res = g.queryRaw(box, consumer);
            if (res != null) {
                cir.setReturnValue(res);
            }
        }
    }

    @Inject(
        method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
        at = @At("HEAD"),
        cancellable = true
    )
    private <U extends T> void nephritis$fastGetEntitiesTyped(
        EntityTypeTest<T, U> filter,
        AABB box,
        AbortableIterationConsumer<? super U> consumer,
        CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir
    ) {
        SectionSpatialGrid g = nephritis$ensureGrid();
        if (g != null) {
            AbortableIterationConsumer.Continuation res = g.queryTyped(filter, box, consumer);
            if (res != null) {
                cir.setReturnValue(res);
            }
        }
    }
}
