package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.VoxelShapeFlatAccess;
//? if >=1.21.5 {
/*import net.minecraft.core.Vec3i;
*///? }
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockCollisions.class)
public abstract class BlockCollisionsMixin {
    @Shadow @Final private AABB box;

    //? if >=1.21.5 {
    /*@Redirect(
        method = "computeNext()Ljava/lang/Object;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/shapes/VoxelShape;move(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            ordinal = 1
        )
    )
    private VoxelShape nephritis$skipDisjointMove(VoxelShape shape, Vec3i offset) {
        if (!VoxelShapeFlatAccess.intersectsOffset(shape, offset.getX(), offset.getY(), offset.getZ(), this.box)) {
            return Shapes.empty();
        }
        return shape.move(offset);
    }
    *///? } else {
    @Redirect(
        method = "computeNext()Ljava/lang/Object;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/shapes/VoxelShape;move(DDD)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            ordinal = 1
        )
    )
    private VoxelShape nephritis$skipDisjointMove(VoxelShape shape, double x, double y, double z) {
        if (!VoxelShapeFlatAccess.intersectsOffset(shape, x, y, z, this.box)) {
            return Shapes.empty();
        }
        return shape.move(x, y, z);
    }
    //? }
}
