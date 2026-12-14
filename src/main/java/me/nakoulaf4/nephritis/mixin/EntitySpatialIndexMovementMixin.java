package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntitySpatialIndexMovementMixin {

    @Inject(method = "setBoundingBox(Lnet/minecraft/world/phys/AABB;)V", at = @At("TAIL"))
    private void nephritis$updateQueryIndexBox(AABB box, CallbackInfo ci) {
        EntityQueryIndex.onEntityMoved((Entity) (Object) this);
    }
}
