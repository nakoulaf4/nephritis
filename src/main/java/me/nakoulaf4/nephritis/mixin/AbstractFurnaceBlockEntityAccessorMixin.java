package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.ticker.BlockEntityTickerGate.AbstractFurnaceBlockEntityAccessor;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractFurnaceBlockEntity.class)
public interface AbstractFurnaceBlockEntityAccessorMixin extends AbstractFurnaceBlockEntityAccessor {
    //? if >=1.21.4 {
    /*@Override
    @Accessor("litTimeRemaining")
    int nephritis$getLitTimeRemaining();

    @Override
    @Accessor("cookingTimer")
    int nephritis$getCookingProgress();
    *///? } else {
    @Override
    @Accessor("litTime")
    int nephritis$getLitTimeRemaining();

    @Override
    @Accessor("cookingProgress")
    int nephritis$getCookingProgress();
    //? }
}
