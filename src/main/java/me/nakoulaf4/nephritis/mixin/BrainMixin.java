package me.nakoulaf4.nephritis.mixin;

import com.google.common.collect.ImmutableList;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.schedule.Activity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Mixin(value = Brain.class, priority = 900)
public abstract class BrainMixin<E extends LivingEntity> {
    @Mutable @Shadow @Final private Map<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> memories;
    @Shadow @Final private Map<Integer, Map<Activity, Set<BehaviorControl<? super E>>>> availableBehaviorsByPriority;
    @Shadow @Final private Set<Activity> activeActivities;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void nephritis$fastMemoriesMap(CallbackInfo ci) {
        if (!(this.memories instanceof Reference2ReferenceOpenHashMap)) {
            this.memories = new Reference2ReferenceOpenHashMap<>(this.memories);
        }
    }

    @Unique private BehaviorControl<? super E>[] nephritis$activeBehaviors;
    @Unique private Activity[] nephritis$activeBehaviorActivities;
    @Unique private boolean nephritis$behaviorsDirty = true;
    @Unique private final ArrayList<BehaviorControl<? super E>> nephritis$running = new ArrayList<>(4);

    @Unique
    @SuppressWarnings("unchecked")
    private BehaviorControl<? super E>[] nephritis$getActiveBehaviors() {
        BehaviorControl<? super E>[] cached = this.nephritis$activeBehaviors;
        if (cached != null && !this.nephritis$behaviorsDirty) {
            return cached;
        }
        ArrayList<BehaviorControl<? super E>> flat = new ArrayList<>(16);
        ArrayList<Activity> acts = new ArrayList<>(16);
        Set<Activity> active = this.activeActivities;
        for (Map<Activity, Set<BehaviorControl<? super E>>> byActivity : this.availableBehaviorsByPriority.values()) {
            for (Map.Entry<Activity, Set<BehaviorControl<? super E>>> entry : byActivity.entrySet()) {
                Activity act = entry.getKey();
                if (active.contains(act)) {
                    for (BehaviorControl<? super E> b : entry.getValue()) {
                        flat.add(b);
                        acts.add(act);
                    }
                }
            }
        }
        BehaviorControl<? super E>[] arr = flat.toArray(new BehaviorControl[0]);
        this.nephritis$activeBehaviors = arr;
        this.nephritis$activeBehaviorActivities = acts.toArray(new Activity[0]);
        this.nephritis$behaviorsDirty = false;
        return arr;
    }

    @Inject(method = "setCoreActivities(Ljava/util/Set;)V", at = @At("TAIL"))
    private void nephritis$dirtyCore(Set<Activity> activities, CallbackInfo ci) {
        this.nephritis$behaviorsDirty = true;
    }

    @Inject(method = "setActiveActivity(Lnet/minecraft/world/entity/schedule/Activity;)V", at = @At("TAIL"))
    private void nephritis$dirtyActive(Activity activity, CallbackInfo ci) {
        this.nephritis$behaviorsDirty = true;
    }

    @Inject(method = "removeAllBehaviors()V", at = @At("TAIL"))
    private void nephritis$dirtyRemove(CallbackInfo ci) {
        this.nephritis$behaviorsDirty = true;
        this.nephritis$activeBehaviors = null;
        this.nephritis$running.clear();
    }

    //? if >=26.1 {
    /*@Inject(
        method = "addActivity(Lnet/minecraft/world/entity/schedule/Activity;Lcom/google/common/collect/ImmutableList;Ljava/util/Set;Ljava/util/Set;)V",
        at = @At("TAIL")
    )
    *///? } else {
    @Inject(
        method = "addActivityAndRemoveMemoriesWhenStopped(Lnet/minecraft/world/entity/schedule/Activity;Lcom/google/common/collect/ImmutableList;Ljava/util/Set;Ljava/util/Set;)V",
        at = @At("TAIL")
    )
    //? }
    private void nephritis$dirtyAdd(
        Activity activity,
        ImmutableList<? extends Pair<Integer, ? extends BehaviorControl<? super E>>> tasks,
        Set<Pair<MemoryModuleType<?>, MemoryStatus>> conditions,
        Set<MemoryModuleType<?>> memoriesToErase,
        CallbackInfo ci
    ) {
        this.nephritis$behaviorsDirty = true;
    }

    @Inject(method = "stopAll(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("TAIL"))
    private void nephritis$clearRunningOnStopAll(ServerLevel level, E entity, CallbackInfo ci) {
        this.nephritis$running.clear();
    }

    @Inject(
        method = "startEachNonRunningBehavior(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastStartBehaviors(ServerLevel level, E entity, CallbackInfo ci) {
        long gameTime = ServerTickClock.gameTime(level);
        BehaviorControl<? super E>[] active = nephritis$getActiveBehaviors();
        Activity[] acts = this.nephritis$activeBehaviorActivities;
        ArrayList<BehaviorControl<? super E>> running = this.nephritis$running;
        for (int i = 0, len = active.length; i < len; i++) {
            if (this.nephritis$behaviorsDirty && !this.activeActivities.contains(acts[i])) {
                continue;
            }
            BehaviorControl<? super E> behavior = active[i];
            if (behavior.getStatus() == Behavior.Status.STOPPED) {
                if (behavior.tryStart(level, entity, gameTime) && behavior.getStatus() == Behavior.Status.RUNNING) {
                    running.add(behavior);
                }
            }
        }
        ci.cancel();
    }

    @Inject(
        method = "tickEachRunningBehavior(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$fastTickRunningBehaviors(ServerLevel level, E entity, CallbackInfo ci) {
        long gameTime = ServerTickClock.gameTime(level);
        ArrayList<BehaviorControl<? super E>> running = this.nephritis$running;
        for (int i = 0; i < running.size(); ) {
            BehaviorControl<? super E> behavior = running.get(i);
            if (behavior.getStatus() == Behavior.Status.RUNNING) {
                behavior.tickOrStop(level, entity, gameTime);
            }
            if (behavior.getStatus() != Behavior.Status.RUNNING) {
                running.remove(i);
            } else {
                i++;
            }
        }
        ci.cancel();
    }
}
