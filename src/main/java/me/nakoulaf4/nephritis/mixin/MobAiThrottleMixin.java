package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.JumpControl;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.sensing.Sensing;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Mob.class, priority = 900)
public abstract class MobAiThrottleMixin extends LivingEntity {
    @Shadow @Final private Sensing sensing;
    @Shadow @Final protected GoalSelector goalSelector;
    @Shadow @Final protected GoalSelector targetSelector;
    @Shadow protected PathNavigation navigation;
    @Shadow protected MoveControl moveControl;
    @Shadow protected LookControl lookControl;
    @Shadow protected JumpControl jumpControl;

    protected MobAiThrottleMixin() {
        super(null, null);
    }

    @Inject(method = "serverAiStep()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$throttleDistantAi(CallbackInfo ci) {
        Mob self = (Mob) (Object) this;
        int mode = DynamicAiThrottle.classifyTick(self);
        if (mode == DynamicAiThrottle.TICK_FULL) {
            if (!EntitySoAManager.shouldSoftSleep(self)) {
                return;
            }
            this.noActionTime++;
            if (!this.navigation.isDone()) {
                this.navigation.tick();
            }
            this.moveControl.tick();
            this.lookControl.tick();
            this.jumpControl.tick();
            ci.cancel();
            return;
        }
        this.noActionTime++;
        if (mode == DynamicAiThrottle.TICK_SLOW_GOALS) {
            this.sensing.tick();
            this.targetSelector.tickRunningGoals(false);
            this.goalSelector.tickRunningGoals(false);
            if (!this.navigation.isDone()) {
                this.navigation.tick();
            }
            this.moveControl.tick();
            this.lookControl.tick();
            this.jumpControl.tick();
        } else if (mode == DynamicAiThrottle.TICK_SLOW_MOVE) {
            if (!this.navigation.isDone()) {
                this.navigation.tick();
            }
            this.moveControl.tick();
            this.lookControl.tick();
            this.jumpControl.tick();
        } else {
            this.jumpControl.tick();
        }
        ci.cancel();
    }
}
