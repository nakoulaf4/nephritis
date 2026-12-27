package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.VoxelShapeFlatAccess;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VoxelShape.class)
public abstract class VoxelShapeMixin implements VoxelShapeFlatAccess.ShapeFlat {
    @Shadow @Final protected DiscreteVoxelShape shape;

    @Unique
    private volatile byte nephritis$emptyState;

    @Unique
    private volatile double[] nephritis$flatBoxes;

    @Override
    public boolean nephritis$isEmptyFast() {
        byte s = this.nephritis$emptyState;
        if (s != 0) return s == 2;
        boolean empty = this.shape.isEmpty();
        this.nephritis$emptyState = empty ? (byte) 2 : (byte) 1;
        return empty;
    }

    @Override
    public double[] nephritis$flatBoxes() {
        double[] b = this.nephritis$flatBoxes;
        if (b != null) return b;
        if (nephritis$isEmptyFast()) {
            this.nephritis$flatBoxes = VoxelShapeFlatAccess.EMPTY_BOXES;
            return VoxelShapeFlatAccess.EMPTY_BOXES;
        }
        b = VoxelShapeFlatAccess.extractBoxes((VoxelShape) (Object) this);
        this.nephritis$flatBoxes = b;
        return b;
    }

    @Override
    public void nephritis$seedFlatBoxes(double[] boxes) {
        this.nephritis$flatBoxes = boxes;
        this.nephritis$emptyState = boxes.length == 0 ? (byte) 2 : (byte) 1;
    }

    @Inject(method = "isEmpty()Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastIsEmpty(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(nephritis$isEmptyFast());
    }

    @Inject(
        method = "move(DDD)Lnet/minecraft/world/phys/shapes/VoxelShape;",
        at = @At("RETURN")
    )
    private void nephritis$propagateFlatOnMove(double x, double y, double z, CallbackInfoReturnable<VoxelShape> cir) {
        if (x == 0.0D && y == 0.0D && z == 0.0D) return;
        double[] src = this.nephritis$flatBoxes;
        if (src != null && src.length >= 6) {
            VoxelShape moved = cir.getReturnValue();
            if (moved != null && (Object) moved != this && moved instanceof VoxelShapeFlatAccess.ShapeFlat flat) {
                flat.nephritis$seedFlatBoxes(VoxelShapeFlatAccess.translate(src, x, y, z));
            }
        }
    }

    @Inject(
        method = "collide(Lnet/minecraft/core/Direction$Axis;Lnet/minecraft/world/phys/AABB;D)D",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastCollide(Direction.Axis axis, AABB box, double maxDist, CallbackInfoReturnable<Double> cir) {
        if (nephritis$isEmptyFast()) {
            cir.setReturnValue(maxDist);
            return;
        }
        if (Math.abs(maxDist) < VoxelShapeFlatAccess.EPS) {
            cir.setReturnValue(0.0D);
            return;
        }
        double[] boxes = nephritis$flatBoxes();
        if (boxes.length >= 6) {
            double res = VoxelShapeFlatAccess.collide(boxes, axis, box, maxDist);
            if (!Double.isNaN(res)) {
                cir.setReturnValue(res);
            }
        }
    }
}
