package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.GoalFlagMaskAccess;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

//? if >=1.21.4 {
/*import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
*///? } else if >=1.21.1 {
/*import net.minecraft.util.profiling.ProfilerFiller;
import java.util.function.Supplier;
*///? }

@Mixin(value = GoalSelector.class, priority = 900)
public abstract class GoalSelectorFastMixin {
    //? if >=1.21.1 {
    /*@Shadow @Final private static WrappedGoal NO_GOAL;
    @Shadow @Final private Map<Goal.Flag, WrappedGoal> lockedFlags;
    @Shadow @Final private Set<WrappedGoal> availableGoals;
    @Shadow @Final private EnumSet<Goal.Flag> disabledFlags;
    //? if <1.21.4 {
    @Shadow @Final private Supplier<ProfilerFiller> profiler;
    //? }

    @Shadow public abstract void tickRunningGoals(boolean tickAllRunning);

    @Unique private static final Goal.Flag[] NEPHRITIS_FLAGS = Goal.Flag.values();
    @Unique private static final boolean NEPHRITIS_BITMASK_OK = NEPHRITIS_FLAGS.length <= 30;

    @Unique private WrappedGoal[] nephritis$flatGoals;
    @Unique private int nephritis$everyTickMask;
    @Unique private int nephritis$knownVanillaMask;
    @Unique private int nephritis$cachedSize = -1;
    @Unique private final WrappedGoal[] nephritis$lockedArr = new WrappedGoal[NEPHRITIS_FLAGS.length];
    @Unique private int nephritis$disabledMask;
    @Unique private boolean nephritis$dirty = true;

    @Inject(method = "addGoal(ILnet/minecraft/world/entity/ai/goal/Goal;)V", at = @At("TAIL"))
    private void nephritis$dirtyOnAdd(int priority, Goal goal, CallbackInfo ci) {
        this.nephritis$dirty = true;
    }

    @Inject(method = "removeGoal(Lnet/minecraft/world/entity/ai/goal/Goal;)V", at = @At("TAIL"))
    private void nephritis$dirtyOnRemove(Goal goal, CallbackInfo ci) {
        this.nephritis$dirty = true;
    }

    @Inject(method = "removeAllGoals(Ljava/util/function/Predicate;)V", at = @At("TAIL"))
    private void nephritis$dirtyOnRemoveAll(java.util.function.Predicate<Goal> filter, CallbackInfo ci) {
        this.nephritis$dirty = true;
    }

    @Inject(method = "disableControlFlag(Lnet/minecraft/world/entity/ai/goal/Goal$Flag;)V", at = @At("TAIL"))
    private void nephritis$onDisableFlag(Goal.Flag flag, CallbackInfo ci) {
        if (NEPHRITIS_BITMASK_OK) this.nephritis$disabledMask |= (1 << flag.ordinal());
    }

    @Inject(method = "enableControlFlag(Lnet/minecraft/world/entity/ai/goal/Goal$Flag;)V", at = @At("TAIL"))
    private void nephritis$onEnableFlag(Goal.Flag flag, CallbackInfo ci) {
        if (NEPHRITIS_BITMASK_OK) this.nephritis$disabledMask &= ~(1 << flag.ordinal());
    }

    @Unique
    private static int nephritis$flagMask(EnumSet<Goal.Flag> flags) {
        if (flags == null || flags.isEmpty()) return 0;
        int m = 0;
        for (Goal.Flag f : flags) {
            m |= (1 << f.ordinal());
        }
        return m;
    }

    @Unique
    private void nephritis$syncFlat() {
        int sz = this.availableGoals.size();
        if (!this.nephritis$dirty && this.nephritis$flatGoals != null && this.nephritis$cachedSize == sz) {
            return;
        }
        WrappedGoal[] arr = new WrappedGoal[sz];
        int etMask = 0;
        int knownMask = 0;
        int i = 0;
        for (WrappedGoal wg : this.availableGoals) {
            arr[i] = wg;
            if (i < 32) {
                Goal g = wg.getGoal();
                if (g != null && g.getClass().getName().startsWith("net.minecraft.")) {
                    knownMask |= (1 << i);
                    if (g.requiresUpdateEveryTick()) {
                        etMask |= (1 << i);
                    }
                }
            }
            i++;
        }
        this.nephritis$flatGoals = arr;
        this.nephritis$everyTickMask = etMask;
        this.nephritis$knownVanillaMask = knownMask;
        this.nephritis$cachedSize = sz;
        this.nephritis$dirty = false;
        this.nephritis$disabledMask = nephritis$flagMask(this.disabledFlags);
        for (int k = 0; k < NEPHRITIS_FLAGS.length; k++) {
            WrappedGoal cur = this.lockedFlags.get(NEPHRITIS_FLAGS[k]);
            this.nephritis$lockedArr[k] = cur != null ? cur : NO_GOAL;
        }
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastTick(CallbackInfo ci) {
        if (!NEPHRITIS_BITMASK_OK) return;
        nephritis$syncFlat();
        //? if >=1.21.4 {
        ProfilerFiller prof = Profiler.get();
        //? } else {
        ProfilerFiller prof = this.profiler.get();
        //? }
        WrappedGoal[] goals = this.nephritis$flatGoals;
        int n = goals.length;
        WrappedGoal[] locked = this.nephritis$lockedArr;

        prof.push("goalCleanup");
        for (int i = 0; i < n; i++) {
            WrappedGoal wg = goals[i];
            if (wg.isRunning()) {
                int m = ((GoalFlagMaskAccess) wg.getGoal()).nephritis$getFlagMask();
                if ((m & this.nephritis$disabledMask) != 0 || !wg.canContinueToUse()) {
                    wg.stop();
                }
            }
        }
        for (int k = 0; k < locked.length; k++) {
            WrappedGoal cur = locked[k];
            if (cur != NO_GOAL && !cur.isRunning()) {
                locked[k] = NO_GOAL;
                this.lockedFlags.remove(NEPHRITIS_FLAGS[k]);
            }
        }
        prof.pop();

        prof.push("goalUpdate");
        for (int i = 0; i < n; i++) {
            WrappedGoal wg = goals[i];
            if (wg.isRunning()) continue;
            int m = ((GoalFlagMaskAccess) wg.getGoal()).nephritis$getFlagMask();
            if ((m & this.nephritis$disabledMask) != 0) continue;
            boolean canUseControls = true;
            for (int bits = m; bits != 0; bits &= bits - 1) {
                int k = Integer.numberOfTrailingZeros(bits);
                WrappedGoal holder = locked[k];
                if (holder != NO_GOAL && !holder.canBeReplacedBy(wg)) {
                    canUseControls = false;
                    break;
                }
            }
            if (!canUseControls || !wg.canUse()) continue;
            for (int bits = m; bits != 0; bits &= bits - 1) {
                int k = Integer.numberOfTrailingZeros(bits);
                WrappedGoal holder = locked[k];
                if (holder != NO_GOAL) holder.stop();
                locked[k] = wg;
                this.lockedFlags.put(NEPHRITIS_FLAGS[k], wg);
            }
            wg.start();
        }
        prof.pop();

        prof.push("goalTick");
        for (int i = 0; i < n; i++) {
            WrappedGoal wg = goals[i];
            if (wg.isRunning()) {
                wg.tick();
            }
        }
        prof.pop();
        ci.cancel();
    }

    @Inject(method = "tickRunningGoals(Z)V", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastTickRunningGoals(boolean tickAllRunning, CallbackInfo ci) {
        if (!NEPHRITIS_BITMASK_OK) return;
        nephritis$syncFlat();
        //? if >=1.21.4 {
        ProfilerFiller prof = Profiler.get();
        //? } else {
        ProfilerFiller prof = this.profiler.get();
        //? }
        prof.push("goalTick");
        WrappedGoal[] goals = this.nephritis$flatGoals;
        int n = goals.length;
        if (tickAllRunning) {
            for (int i = 0; i < n; i++) {
                WrappedGoal wg = goals[i];
                if (wg.isRunning()) wg.tick();
            }
        } else {
            int etMask = this.nephritis$everyTickMask;
            int knownMask = this.nephritis$knownVanillaMask;
            for (int i = 0; i < n; i++) {
                WrappedGoal wg = goals[i];
                if (!wg.isRunning()) continue;
                int bit = i < 32 ? (1 << i) : 0;
                if ((etMask & bit) != 0 || ((knownMask & bit) == 0 && wg.requiresUpdateEveryTick())) {
                    wg.tick();
                }
            }
        }
        prof.pop();
        ci.cancel();
    }
    *///? }
}
