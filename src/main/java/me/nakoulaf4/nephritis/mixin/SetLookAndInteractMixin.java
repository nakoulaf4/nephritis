package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.NearestVisibleFastAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.behavior.SetLookAndInteract;
import net.minecraft.world.entity.ai.behavior.declarative.BehaviorBuilder;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = SetLookAndInteract.class, priority = 900)
public abstract class SetLookAndInteractMixin {
    @Inject(
        method = "create(Lnet/minecraft/world/entity/EntityType;I)Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void nephritis$fastSetLookAndInteract(
        EntityType<?> type, int maxDist, CallbackInfoReturnable<BehaviorControl<LivingEntity>> cir
    ) {
        final double maxDistSq = (double) maxDist * (double) maxDist;
        final boolean isPlayer = (type == EntityType.PLAYER);
        cir.setReturnValue(BehaviorBuilder.create(instance -> instance.group(
            instance.registered(MemoryModuleType.LOOK_TARGET),
            instance.absent(MemoryModuleType.INTERACTION_TARGET),
            instance.present(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES)
        ).apply(instance, (lookAcc, interactAcc, nearestAcc) -> (level, mob, gameTime) -> {
            if (isPlayer) {
                List<ServerPlayer> players = level.players();
                int pCount = players.size();
                if (pCount == 0) return false;
                boolean anyNear = false;
                for (int i = 0; i < pCount; i++) {
                    ServerPlayer p = players.get(i);
                    if (p.distanceToSqr(mob) <= maxDistSq) {
                        anyNear = true;
                        break;
                    }
                }
                if (!anyNear) return false;
            }
            NearestVisibleLivingEntities nvle = instance.get(nearestAcc);
            LivingEntity target = ((NearestVisibleFastAccess) nvle).nephritis$findClosestOfType(type, mob, maxDistSq);
            if (target == null) return false;
            interactAcc.set(target);
            lookAcc.set(new EntityTracker(target, true));
            return true;
        })));
    }
}
