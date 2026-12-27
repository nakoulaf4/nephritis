package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.VillagerJobSiteIndex;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(value = Brain.class, priority = 900)
public abstract class BrainJobSiteEpochMixin {
    @Inject(method = "setMemoryInternal", at = @At("HEAD"))
    private <U> void nephritis$trackJobSiteChange(MemoryModuleType<U> type, Optional<? extends ExpirableValue<U>> value, CallbackInfo ci) {
        if (type == MemoryModuleType.JOB_SITE || type == MemoryModuleType.POTENTIAL_JOB_SITE) {
            VillagerJobSiteIndex.bumpEpoch();
        }
    }
}
