package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.VillagerJobSiteIndex;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.PoiCompetitorScan;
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

@Mixin(value = PoiCompetitorScan.class, priority = 900)
public abstract class PoiCompetitorScanMixin {
    @Shadow
    private static Villager selectWinner(Villager first, Villager second) {
        throw new AssertionError();
    }

    //? if >=1.21.5 {
    /*@Shadow
    private static boolean hasMatchingProfession(Holder<PoiType> poiType, Holder<VillagerProfession> profession) {
        throw new AssertionError();
    }
    *///? } else {
    @Shadow
    private static boolean hasMatchingProfession(Holder<PoiType> poiType, VillagerProfession profession) {
        throw new AssertionError();
    }
    //? }

    @Inject(method = "competesForSameJobsite", at = @At("HEAD"), cancellable = true)
    private static void nephritis$professionFirstCheck(
        GlobalPos jobSite,
        Holder<PoiType> poiType,
        Villager other,
        CallbackInfoReturnable<Boolean> cir
    ) {
        //? if >=1.21.5 {
        /*if (!hasMatchingProfession(poiType, other.getVillagerData().profession())) {
            cir.setReturnValue(false);
            return;
        }
        *///? } else {
        if (!hasMatchingProfession(poiType, other.getVillagerData().getProfession())) {
            cir.setReturnValue(false);
            return;
        }
        //? }
        Optional<GlobalPos> mem = other.getBrain().getMemory(MemoryModuleType.JOB_SITE);
        cir.setReturnValue(mem.isPresent() && jobSite.equals(mem.get()));
    }

    @Inject(method = "create()Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;", at = @At("HEAD"), cancellable = true)
    private static void nephritis$zeroStreamCompetitorScan(CallbackInfoReturnable<BehaviorControl<Villager>> cir) {
        cir.setReturnValue(BehaviorBuilder.create(instance -> instance.group(
            instance.present(MemoryModuleType.JOB_SITE),
            instance.present(MemoryModuleType.NEAREST_LIVING_ENTITIES)
        ).apply(instance, (jobSiteAcc, nearestAcc) -> (level, villager, gameTime) -> {
            GlobalPos jobSite = instance.get(jobSiteAcc);
            if (VillagerJobSiteIndex.isSoleJobSiteClaimant(level, villager, jobSite)) {
                return true;
            }
            Optional<Holder<PoiType>> poiOpt = level.getPoiManager().getType(jobSite.pos());
            if (poiOpt.isPresent()) {
                Holder<PoiType> poiType = poiOpt.get();
                List<LivingEntity> nearby = instance.get(nearestAcc);
                Villager winner = villager;
                for (int i = 0, n = nearby.size(); i < n; i++) {
                    LivingEntity cand = nearby.get(i);
                    if (cand == villager || !(cand instanceof Villager other) || !other.isAlive()) continue;
                    //? if >=1.21.5 {
                    /*if (!hasMatchingProfession(poiType, other.getVillagerData().profession())) continue;
                    *///? } else {
                    if (!hasMatchingProfession(poiType, other.getVillagerData().getProfession())) continue;
                    //? }
                    Optional<GlobalPos> otherSite = other.getBrain().getMemory(MemoryModuleType.JOB_SITE);
                    if (otherSite.isPresent() && jobSite.equals(otherSite.get())) {
                        winner = selectWinner(winner, other);
                    }
                }
            }
            return true;
        })));
    }
}
