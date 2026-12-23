package me.nakoulaf4.nephritis.mixin.gale;

import com.google.common.collect.ImmutableSet;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.SecondaryPoiSensor;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.npc.villager.Villager;
*///? } else {
import net.minecraft.world.entity.npc.Villager;
//? }
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(SecondaryPoiSensor.class)
public abstract class SecondaryPoiSensorMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/villager/Villager;)V", at = @At("HEAD"), cancellable = true)
    *///? } else {
    @Inject(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;)V", at = @At("HEAD"), cancellable = true)
    //? }
    private void nephritis$fastSecondaryPoi(ServerLevel level, Villager entity, CallbackInfo ci) {
        if (!GaleOptimizations.isEnabled()) return;
        //? if >=1.21.5 {
        /*ImmutableSet<Block> secondaryPoi = entity.getVillagerData().profession().value().secondaryPoi();
        *///? } else {
        ImmutableSet<Block> secondaryPoi = entity.getVillagerData().getProfession().secondaryPoi();
        //? }
        Brain<?> brain = entity.getBrain();
        if (secondaryPoi.isEmpty()) {
            GaleOptimizations.SECONDARY_POI_SKIPS.incrementAndGet();
            brain.eraseMemory(MemoryModuleType.SECONDARY_JOB_SITE);
            ci.cancel();
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        BlockPos center = entity.blockPosition();
        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        List<GlobalPos> found = new ArrayList<>();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    pos.set(cx + dx, cy + dy, cz + dz);
                    if (secondaryPoi.contains(level.getBlockState(pos).getBlock())) {
                        found.add(GlobalPos.of(dim, pos.immutable()));
                    }
                }
            }
        }
        if (!found.isEmpty()) {
            brain.setMemory(MemoryModuleType.SECONDARY_JOB_SITE, found);
        } else {
            brain.eraseMemory(MemoryModuleType.SECONDARY_JOB_SITE);
        }
        ci.cancel();
    }
}
