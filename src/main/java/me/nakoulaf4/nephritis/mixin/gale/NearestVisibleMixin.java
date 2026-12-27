package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.entity.NearestVisibleFastAccess;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

@Mixin(NearestVisibleLivingEntities.class)
public abstract class NearestVisibleMixin implements NearestVisibleFastAccess {
    @Shadow @Final private List<LivingEntity> nearbyEntities;
    @Shadow @Final private Predicate<LivingEntity> lineOfSightTest;

    @Override
    public LivingEntity nephritis$findClosestOfType(EntityType<?> type, LivingEntity origin, double maxDistSq) {
        List<LivingEntity> list = this.nearbyEntities;
        int n = list.size();
        if (n == 0) return null;
        Predicate<LivingEntity> los = this.lineOfSightTest;
        for (int i = 0; i < n; i++) {
            LivingEntity entity = list.get(i);
            if (entity.getType() == type && entity.distanceToSqr(origin) <= maxDistSq && los.test(entity)) {
                return entity;
            }
        }
        return null;
    }

    @Inject(method = "findClosest", at = @At("HEAD"), cancellable = true)
    private void nephritis$findClosestIndexed(Predicate<LivingEntity> predicate, CallbackInfoReturnable<Optional<LivingEntity>> cir) {
        if (!GaleOptimizations.isEnabled()) return;
        List<LivingEntity> list = this.nearbyEntities;
        int n = list.size();
        if (n == 0) {
            cir.setReturnValue(Optional.empty());
            return;
        }
        Predicate<LivingEntity> los = this.lineOfSightTest;
        for (int i = 0; i < n; i++) {
            LivingEntity entity = list.get(i);
            if (predicate.test(entity) && los.test(entity)) {
                cir.setReturnValue(Optional.of(entity));
                return;
            }
        }
        cir.setReturnValue(Optional.empty());
    }
}
