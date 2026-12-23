package me.nakoulaf4.nephritis.mixin.gale;

//? if >=1.21 {
/*import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.MobSensor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;

@Mixin(MobSensor.class)
public abstract class MobSensorMixin<T extends LivingEntity> {
    @Shadow @Final private BiPredicate<T, LivingEntity> mobTest;
    @Shadow public abstract void mobDetected(T entity);

    @Inject(method = "checkForMobsNearby", at = @At("HEAD"), cancellable = true)
    private void nephritis$checkNoStream(T entity, CallbackInfo ci) {
        if (!GaleOptimizations.isEnabled()) return;
        Optional<List<LivingEntity>> mem = entity.getBrain().getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES);
        if (mem.isPresent()) {
            List<LivingEntity> list = mem.get();
            for (int i = 0, n = list.size(); i < n; i++) {
                if (this.mobTest.test(entity, list.get(i))) {
                    this.mobDetected(entity);
                    break;
                }
            }
        }
        ci.cancel();
    }
}
*///? } else {
public abstract class MobSensorMixin {
}
//? }
