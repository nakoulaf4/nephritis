package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.hopper.HopperExtractHint;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

//? if <1.21.1 {
import java.util.stream.IntStream;
//? }

@Mixin(HopperBlockEntity.class)
public abstract class HopperExtractHintMixin {
    //? if >=1.21.1 {
    /*@Shadow
    private static int[] getSlots(Container container, Direction direction) {
        throw new AssertionError();
    }

    @Redirect(
        method = "suckInItems(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getSlots(Lnet/minecraft/world/Container;Lnet/minecraft/core/Direction;)[I"
        )
    )
    private static int[] nephritis$reorderSourceSlots(Container container, Direction direction) {
        return HopperExtractHint.reorderArray(container, direction, getSlots(container, direction));
    }
    *///? } else {
    @Shadow
    private static IntStream getSlots(Container container, Direction direction) {
        throw new AssertionError();
    }

    @Redirect(
        method = "suckInItems(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getSlots(Lnet/minecraft/world/Container;Lnet/minecraft/core/Direction;)Ljava/util/stream/IntStream;"
        )
    )
    private static IntStream nephritis$reorderSourceSlots(Container container, Direction direction) {
        return HopperExtractHint.reorder(
            container,
            direction,
            getSlots(container, direction)
        );
    }
    //? }
}
