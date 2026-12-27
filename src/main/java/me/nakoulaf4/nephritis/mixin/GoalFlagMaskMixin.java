package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.GoalFlagMaskAccess;
import net.minecraft.world.entity.ai.goal.Goal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.EnumSet;

@Mixin(Goal.class)
public abstract class GoalFlagMaskMixin implements GoalFlagMaskAccess {
    @Unique
    private int nephritis$flagMask;

    @Override
    public int nephritis$getFlagMask() {
        return this.nephritis$flagMask;
    }

    @Inject(method = "setFlags(Ljava/util/EnumSet;)V", at = @At("TAIL"))
    private void nephritis$updateFlagMask(EnumSet<Goal.Flag> flags, CallbackInfo ci) {
        int m = 0;
        if (flags != null && !flags.isEmpty()) {
            for (Goal.Flag f : flags) {
                m |= (1 << f.ordinal());
            }
        }
        this.nephritis$flagMask = m;
    }
}
