package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.FlatEntityTickList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

@Mixin(EntityTickList.class)
public abstract class EntityTickListMixin {
    @Unique
    private final FlatEntityTickList nephritis$flat = new FlatEntityTickList();

    @Inject(method = "add(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void nephritis$flatAdd(Entity entity, CallbackInfo ci) {
        this.nephritis$flat.add(entity);
        ci.cancel();
    }

    @Inject(method = "remove(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void nephritis$flatRemove(Entity entity, CallbackInfo ci) {
        this.nephritis$flat.remove(entity);
        ci.cancel();
    }

    @Inject(method = "contains(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$flatContains(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(this.nephritis$flat.contains(entity));
    }

    @Inject(method = "forEach(Ljava/util/function/Consumer;)V", at = @At("HEAD"), cancellable = true)
    private void nephritis$flatForEach(Consumer<Entity> action, CallbackInfo ci) {
        this.nephritis$flat.forEach(action);
        ci.cancel();
    }
}
