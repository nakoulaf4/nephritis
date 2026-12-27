package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.VoxelShapeFlatAccess;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Shapes.class)
public abstract class ShapesFastMixin {
    @Inject(
        method = "joinIsNotEmpty(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/BooleanOp;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void nephritis$fastJoinAnd(VoxelShape first, VoxelShape second, BooleanOp op, CallbackInfoReturnable<Boolean> cir) {
        if (op == BooleanOp.AND) {
            int fast = VoxelShapeFlatAccess.joinAndNotEmpty(first, second);
            if (fast >= 0) {
                cir.setReturnValue(fast == 1);
            }
        }
    }
}
