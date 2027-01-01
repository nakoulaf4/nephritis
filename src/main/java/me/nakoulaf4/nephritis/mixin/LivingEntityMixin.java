package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.FastLineOfSight;
import me.nakoulaf4.nephritis.soa.EntitySoAAccess;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import me.nakoulaf4.nephritis.soa.EntitySoAStore;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LivingEntity.class, priority = 900)
public abstract class LivingEntityMixin {
    @Inject(method = "pushEntities()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$batchCramming(CallbackInfo ci) {
        Object self = this;
        if (self instanceof Mob mob) {
            EntitySoAStore store = ((EntitySoAAccess) mob).nephritis$soaStore();
            if (store != null && store.isBatchActive() && EntitySoAManager.isPhase1Cramming()) {
                if (store.handlePushEntities(mob)) {
                    ci.cancel();
                }
                return;
            }
            if (CrammingDispatcher.handle(mob)) {
                ci.cancel();
            }
        }
    }

    @Inject(
        method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastLineOfSight(Entity target, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        Level level = self.level();
        if (level instanceof ServerLevel serverLevel) {
            int res = FastLineOfSight.check(serverLevel, self, target);
            if (res >= 0) {
                cir.setReturnValue(res == 1);
            }
        }
    }
}
