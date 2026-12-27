package me.nakoulaf4.nephritis.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
//? if <1.21.10 {
import net.minecraft.network.protocol.game.DebugPackets;
//? }
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.behavior.YieldJobSite;
import net.minecraft.world.entity.ai.behavior.declarative.BehaviorBuilder;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiType;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
*///? } else {
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
//? }
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;

@Mixin(value = YieldJobSite.class, priority = 900)
public abstract class YieldJobSiteMixin {
    @Shadow
    private static boolean nearbyWantsJobsite(Holder<PoiType> poiType, Villager villager, BlockPos pos) {
        throw new AssertionError();
    }

    @Inject(method = "create(F)Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;", at = @At("HEAD"), cancellable = true)
    private static void nephritis$zeroStreamYieldJobSite(float speedModifier, CallbackInfoReturnable<BehaviorControl<Villager>> cir) {
        cir.setReturnValue(BehaviorBuilder.create(instance -> instance.group(
            instance.present(MemoryModuleType.POTENTIAL_JOB_SITE),
            instance.absent(MemoryModuleType.JOB_SITE),
            instance.present(MemoryModuleType.NEAREST_LIVING_ENTITIES),
            instance.registered(MemoryModuleType.WALK_TARGET),
            instance.registered(MemoryModuleType.LOOK_TARGET)
        ).apply(instance, (potentialAcc, jobAcc, nearestAcc, walkAcc, lookAcc) -> (level, villager, gameTime) -> {
            if (villager.isBaby()) return false;
            //? if >=1.21.5 {
            /*if (!villager.getVillagerData().profession().is(VillagerProfession.NONE)) return false;
            *///? } else {
            if (villager.getVillagerData().getProfession() != VillagerProfession.NONE) return false;
            //? }
            BlockPos pos = instance.get(potentialAcc).pos();
            Optional<Holder<PoiType>> poiOpt = level.getPoiManager().getType(pos);
            if (poiOpt.isEmpty()) return true;
            Holder<PoiType> poiType = poiOpt.get();
            List<LivingEntity> nearby = instance.get(nearestAcc);
            for (int i = 0, n = nearby.size(); i < n; i++) {
                LivingEntity cand = nearby.get(i);
                if (cand == villager || !(cand instanceof Villager other) || !other.isAlive() || other.isBaby()) continue;
                //? if >=1.21.5 {
                /*if (!other.getVillagerData().profession().is(VillagerProfession.NONE)) continue;
                *///? } else {
                if (other.getVillagerData().getProfession() != VillagerProfession.NONE) continue;
                //? }
                if (nearbyWantsJobsite(poiType, other, pos)) {
                    potentialAcc.erase();
                    walkAcc.erase();
                    lookAcc.erase();
                    if (other.getBrain().getMemory(MemoryModuleType.JOB_SITE).isEmpty()) {
                        BehaviorUtils.setWalkAndLookTargetMemories(other, pos, speedModifier, 1);
                        other.getBrain().setMemory(MemoryModuleType.POTENTIAL_JOB_SITE, GlobalPos.of(level.dimension(), pos));
                        //? if >=1.21.10 {
                        /*level.debugSynchronizers().updatePoi(pos);
                        *///? } else {
                        DebugPackets.sendPoiTicketCountPacket(level, pos);
                        //? }
                    }
                    break;
                }
            }
            return true;
        })));
    }
}
