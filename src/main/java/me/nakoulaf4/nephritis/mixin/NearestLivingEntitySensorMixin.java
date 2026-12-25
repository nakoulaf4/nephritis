package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.NearestLivingEntitySort;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Comparator;
import java.util.List;

@Mixin(value = NearestLivingEntitySensor.class, priority = 900)
public abstract class NearestLivingEntitySensorMixin<T extends LivingEntity> {
    @Redirect(
        method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At(value = "INVOKE", target = "Ljava/util/List;sort(Ljava/util/Comparator;)V"),
        require = 0
    )
    private void nephritis$fastDistanceSort(
        List<LivingEntity> list,
        Comparator<? super LivingEntity> comparator,
        ServerLevel level,
        T entity
    ) {
        NearestLivingEntitySort.sortByDistance(list, entity);
    }
}
