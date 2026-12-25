package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.CubeCollisionFastPath;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Entity.class, priority = 900)
public abstract class EntityCubeCollisionMixin {
    @Inject(
        method = "collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastCubeCollide(Vec3 delta, CallbackInfoReturnable<Vec3> cir) {
        Entity self = (Entity) (Object) this;
        if (!(self instanceof Mob) && !(self instanceof ItemEntity) && !(self instanceof PrimedTnt)) return;
        Level level = self.level();
        if (!(level instanceof ServerLevel serverLevel)) return;
        Vec3 moved = CubeCollisionFastPath.collide(serverLevel, self, delta);
        if (moved != null) {
            cir.setReturnValue(moved);
        }
    }
}
