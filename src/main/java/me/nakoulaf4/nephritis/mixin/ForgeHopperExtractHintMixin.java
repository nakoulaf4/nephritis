package me.nakoulaf4.nephritis.mixin;

//? if forge {
import me.nakoulaf4.nephritis.hopper.ExtractHint;
import me.nakoulaf4.nephritis.hopper.HopperExtractHint;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Optional;
import java.util.function.Function;

@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
public abstract class ForgeHopperExtractHintMixin {
    @Redirect(
        method = "extractHook(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Ljava/lang/Boolean;",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/Optional;map(Ljava/util/function/Function;)Ljava/util/Optional;",
            remap = false
        ),
        remap = false
    )
    private static Optional<Boolean> nephritis$extractWithHint(
        Optional<Pair<IItemHandler, Object>> opt,
        Function<? super Pair<IItemHandler, Object>, ? extends Boolean> mapper,
        Level level,
        Hopper dest
    ) {
        if (opt.isPresent()) {
            Pair<IItemHandler, Object> pair = opt.get();
            if (pair.getKey() instanceof InvWrapper inv
                && inv.getInv() instanceof ExtractHint hintAccess
                && !(inv.getInv() instanceof HopperBlockEntity)) {
                return Optional.of(HopperExtractHint.extractFromHandler(dest, inv, hintAccess));
            }
        }
        return opt.map(mapper);
    }
}
//? } else {
/*public abstract class ForgeHopperExtractHintMixin {
}
*///? }
