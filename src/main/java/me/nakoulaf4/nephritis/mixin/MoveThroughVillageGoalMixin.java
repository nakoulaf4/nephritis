package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.VillagePoiFastPath;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MoveThroughVillageGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MoveThroughVillageGoal.class, priority = 900)
public abstract class MoveThroughVillageGoalMixin {
    @Shadow @Final protected PathfinderMob mob;

    @Inject(
        method = "canUse()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isCloseToVillage(Lnet/minecraft/core/BlockPos;I)Z"
        ),
        cancellable = true
    )
    private void nephritis$fastSkipNoVillagePoi(CallbackInfoReturnable<Boolean> cir) {
        if (this.mob.level() instanceof ServerLevel serverLevel
            && !VillagePoiFastPath.canReachOccupiedVillagePoi(serverLevel, this.mob.blockPosition())) {
            cir.setReturnValue(false);
        }
    }
}
