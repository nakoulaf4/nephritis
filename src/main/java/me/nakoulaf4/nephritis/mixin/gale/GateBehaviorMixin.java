package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.GateBehavior;
import net.minecraft.world.entity.ai.behavior.ShufflingList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(GateBehavior.class)
public abstract class GateBehaviorMixin<E extends LivingEntity> {
    @Shadow @Final private ShufflingList<BehaviorControl<? super E>> behaviors;
    @Shadow public abstract void doStop(ServerLevel level, E entity, long gameTime);

    @SuppressWarnings("unchecked")
    @Inject(method = "tickOrStop", at = @At("HEAD"), cancellable = true)
    private void nephritis$tickOrStopNoStream(ServerLevel level, E entity, long gameTime, CallbackInfo ci) {
        if (!GaleOptimizations.isEnabled()) return;
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> entries =
            ((ShufflingListAccessor<BehaviorControl<? super E>>) (Object) this.behaviors).nephritis$entries();
        boolean anyRunning = false;
        for (int i = 0, n = entries.size(); i < n; i++) {
            BehaviorControl<? super E> b = entries.get(i).getData();
            if (b.getStatus() == Behavior.Status.RUNNING) {
                b.tickOrStop(level, entity, gameTime);
                if (b.getStatus() == Behavior.Status.RUNNING) {
                    anyRunning = true;
                }
            }
        }
        if (!anyRunning) {
            this.doStop(level, entity, gameTime);
        }
        ci.cancel();
    }
}
