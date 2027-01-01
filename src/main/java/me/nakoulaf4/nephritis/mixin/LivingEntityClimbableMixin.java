package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.EntitySectionCacheAccess;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if neoforge || forge {
import java.util.Optional;
//? }

@Mixin(value = LivingEntity.class, priority = 900)
public abstract class LivingEntityClimbableMixin {
    @Unique
    private static final EquipmentSlot[] NEPHRITIS_EQUIP_SLOTS = EquipmentSlot.values();

    @Unique
    private boolean nephritis$skipLadderThisCall;

    @Unique
    private boolean nephritis$isBoxSectionNoClimbable(LivingEntity self) {
        Level level = self.level();
        if (level == null || level.isClientSide()) return false;
        if (self instanceof EntitySectionCacheAccess home) {
            return home.nephritis$isPointNoClimbable(
                level, self.getBlockX(), self.getBlockY(), self.getBlockZ(), ServerTickClock.gameTime(level)
            );
        }
        return false;
    }

    //? if >=1.21.1 {
    /*@Redirect(
        method = "onClimbable()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getInBlockState()Lnet/minecraft/world/level/block/state/BlockState;"
        ),
        require = 0
    )
    private BlockState nephritis$skipClimbableStateLookup(LivingEntity self) {
        if (nephritis$isBoxSectionNoClimbable(self)) {
            this.nephritis$skipLadderThisCall = true;
            return Blocks.AIR.defaultBlockState();
        }
        this.nephritis$skipLadderThisCall = false;
        return self.getInBlockState();
    }
    *///? } else {
    @Redirect(
        method = "onClimbable()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getFeetBlockState()Lnet/minecraft/world/level/block/state/BlockState;"
        ),
        require = 0
    )
    private BlockState nephritis$skipClimbableStateLookup1201(LivingEntity self) {
        if (nephritis$isBoxSectionNoClimbable(self)) {
            this.nephritis$skipLadderThisCall = true;
            return Blocks.AIR.defaultBlockState();
        }
        this.nephritis$skipLadderThisCall = false;
        return self.getFeetBlockState();
    }
    //? }

    //? if neoforge {
    /*@Redirect(
        method = "onClimbable()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;isLivingOnLadder(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/LivingEntity;)Ljava/util/Optional;"
        ),
        require = 0
    )
    private Optional<BlockPos> nephritis$skipDryLadderHook(BlockState state, Level level, BlockPos pos, LivingEntity entity) {
        if (this.nephritis$skipLadderThisCall) {
            this.nephritis$skipLadderThisCall = false;
            return Optional.empty();
        }
        return net.neoforged.neoforge.common.CommonHooks.isLivingOnLadder(state, level, pos, entity);
    }
    *///? } else if forge {
    @Redirect(
        method = "onClimbable()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraftforge/common/ForgeHooks;isLivingOnLadder(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/LivingEntity;)Ljava/util/Optional;",
            remap = false
        ),
        require = 0
    )
    private Optional<BlockPos> nephritis$skipDryLadderHookForge(BlockState state, Level level, BlockPos pos, LivingEntity entity) {
        if (this.nephritis$skipLadderThisCall) {
            this.nephritis$skipLadderThisCall = false;
            return Optional.empty();
        }
        return net.minecraftforge.common.ForgeHooks.isLivingOnLadder(state, level, pos, entity);
    }
    //? }

    @Inject(method = "tryAddFrost()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$skipUnfrozenFrostCheck(CallbackInfo ci) {
        if (((LivingEntity) (Object) this).getTicksFrozen() <= 0) {
            ci.cancel();
        }
    }

    @Redirect(
        method = "collectEquipmentChanges()Ljava/util/Map;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/EquipmentSlot;values()[Lnet/minecraft/world/entity/EquipmentSlot;"
        ),
        require = 0
    )
    private EquipmentSlot[] nephritis$cachedEquipSlots() {
        return NEPHRITIS_EQUIP_SLOTS;
    }
}
