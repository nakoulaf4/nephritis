package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.ItemMergeFastPath;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ItemEntity.class, priority = 900)
public abstract class ItemEntityMergeMixin {
    @Inject(method = "mergeWithNeighbours()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$skipIsolatedItemMerge(CallbackInfo ci) {
        if (ItemMergeFastPath.canSkip((ItemEntity) (Object) this)) {
            ci.cancel();
        }
    }
}
