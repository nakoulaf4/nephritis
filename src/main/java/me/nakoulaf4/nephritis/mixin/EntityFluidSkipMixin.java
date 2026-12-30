package me.nakoulaf4.nephritis.mixin;

//? if <26.1 {
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import me.nakoulaf4.nephritis.compat.ForeignMixinGuard;
import me.nakoulaf4.nephritis.entity.EntitySectionCacheAccess;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import me.nakoulaf4.nephritis.world.ServerTickClock;
//? if <1.21.1 {
import net.minecraft.core.BlockPos;
//? }
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
//? }
//? if forge {
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.fluids.FluidType;
import java.util.function.Predicate;
//? } else if neoforge && <26.1 {
/*import net.minecraft.core.Holder;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;
*///? }

//? if <26.1 {
@Mixin(value = Entity.class, priority = 900)
public abstract class EntityFluidSkipMixin {
    @Shadow protected Object2DoubleMap<TagKey<Fluid>> fluidHeight;
    @Shadow protected boolean wasEyeInWater;
    @Shadow @Final private Set<TagKey<Fluid>> fluidOnEyes;
    @Shadow public abstract double getX();
    @Shadow public abstract double getEyeY();
    @Shadow public abstract double getZ();
    @Shadow public abstract Level level();
    @Shadow public abstract AABB getBoundingBox();

    @Unique private long nephritis$probeDryTick = Long.MIN_VALUE;
    @Unique private AABB nephritis$probeDryBox;

    @Unique
    private boolean nephritis$canSkipFluidCached() {
        Entity self = (Entity) (Object) this;
        if (!FluidCheckSkip.isEnabled() || ForeignMixinGuard.fluidSkipForeignMod() != null || self.isInWater()) {
            return false;
        }
        Level lvl = this.level();
        AABB box = this.getBoundingBox();
        if (lvl != null && !lvl.isClientSide()) {
            if (self instanceof EntitySectionCacheAccess home) {
                int flags = home.nephritis$getHomeSectionFlags(lvl, box);
                if ((flags & EntitySectionCacheAccess.FLAG_NO_FLUID) != 0) {
                    return true;
                }
            }
            long now = ServerTickClock.gameTime(lvl);
            if (this.nephritis$probeDryTick == now && this.nephritis$probeDryBox == box) {
                return true;
            }
            if (FluidCheckSkip.canSkip(self)) {
                this.nephritis$probeDryTick = now;
                this.nephritis$probeDryBox = box;
                return true;
            }
            return false;
        }
        return FluidCheckSkip.canSkip(self);
    }
    //? if neoforge {
    /*@Shadow(remap = false) private FluidType forgeFluidTypeOnEyes;
    @Unique private static FluidType nephritis$cachedEmptyType;
    @Unique private static FluidType nephritis$cachedWaterType;
    @Unique private static FluidType nephritis$cachedLavaType;

    @Unique
    private static FluidType nephritis$emptyType() {
        FluidType t = nephritis$cachedEmptyType;
        if (t == null) {
            t = NeoForgeMod.EMPTY_TYPE.value();
            nephritis$cachedEmptyType = t;
        }
        return t;
    }

    @Unique
    private static Object nephritis$fastHolderValue(Holder<?> holder) {
        if (holder == NeoForgeMod.WATER_TYPE) {
            FluidType t = nephritis$cachedWaterType;
            if (t == null) {
                t = NeoForgeMod.WATER_TYPE.value();
                nephritis$cachedWaterType = t;
            }
            return t;
        }
        if (holder == NeoForgeMod.LAVA_TYPE) {
            FluidType t = nephritis$cachedLavaType;
            if (t == null) {
                t = NeoForgeMod.LAVA_TYPE.value();
                nephritis$cachedLavaType = t;
            }
            return t;
        }
        if (holder == NeoForgeMod.EMPTY_TYPE) {
            return nephritis$emptyType();
        }
        return holder.value();
    }

    @Redirect(
        method = "isEyeInFluid(Lnet/minecraft/tags/TagKey;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Holder;value()Ljava/lang/Object;"),
        require = 0
    )
    private Object nephritis$cacheEyeFluidHolder(Holder<?> holder) {
        return nephritis$fastHolderValue(holder);
    }

    @Redirect(
        method = "isInLava()Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Holder;value()Ljava/lang/Object;"),
        require = 0
    )
    private Object nephritis$cacheLavaHolder(Holder<?> holder) {
        return nephritis$fastHolderValue(holder);
    }

    @Redirect(
        method = "isInLava()Z",
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/objects/Object2DoubleMap;getDouble(Ljava/lang/Object;)D"),
        require = 0
    )
    private double nephritis$fastEmptyLavaMap(Object2DoubleMap<?> map, Object key) {
        return map.isEmpty() ? 0.0D : map.getDouble(key);
    }
    *///? } else if forge {
    @Shadow(remap = false) private FluidType forgeFluidTypeOnEyes;
    //? }

    @Inject(
        method = "updateFluidHeightAndDoFluidPushing(Lnet/minecraft/tags/TagKey;D)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$skipVanillaFluidCheck(TagKey<Fluid> fluidTag, double motionScale,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (nephritis$canSkipFluidCached()) {
            if (!this.fluidHeight.isEmpty()) {
                this.fluidHeight.removeDouble(fluidTag);
            }
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "updateFluidOnEyes()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$skipDryFluidOnEyes(CallbackInfo ci) {
        if (this.wasEyeInWater || !this.fluidOnEyes.isEmpty()) return;
        if (!FluidCheckSkip.isEnabled() || ForeignMixinGuard.fluidSkipForeignMod() != null) return;
        //? if neoforge {
        /*if (this.forgeFluidTypeOnEyes != nephritis$emptyType()) return;
        *///? } else if forge {
        if (this.forgeFluidTypeOnEyes != ForgeMod.EMPTY_TYPE.get()) return;
        //? }
        Level lvl = this.level();
        if (lvl != null && !lvl.isClientSide() && ((Object) this) instanceof EntitySectionCacheAccess home) {
            AABB box = this.getBoundingBox();
            double eyeY = this.getEyeY();
            if (eyeY >= box.minY && eyeY <= box.maxY
                && (home.nephritis$getHomeSectionFlags(lvl, box) & EntitySectionCacheAccess.FLAG_NO_FLUID) != 0) {
                ci.cancel();
                return;
            }
        }
        if (FluidCheckSkip.isPointDry((Entity) (Object) this, this.getX(), this.getEyeY(), this.getZ())) {
            ci.cancel();
        }
    }

    //? if >=1.21.1 && <1.21.5 {
    /*@Redirect(
        method = "isInBubbleColumn()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getInBlockState()Lnet/minecraft/world/level/block/state/BlockState;"
        ),
        require = 0
    )
    private BlockState nephritis$skipDryBubbleColumn(Entity self) {
        if (FluidCheckSkip.isEnabled() && ForeignMixinGuard.fluidSkipForeignMod() == null) {
            Level lvl = self.level();
            if (lvl != null && !lvl.isClientSide() && self instanceof EntitySectionCacheAccess home
                && (home.nephritis$getHomeSectionFlags(lvl, self.getBoundingBox()) & EntitySectionCacheAccess.FLAG_NO_FLUID) != 0) {
                return Blocks.AIR.defaultBlockState();
            }
            if (FluidCheckSkip.isBubbleColumnAbsent(self)) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        return self.getInBlockState();
    }
    *///? } else if <1.21.1 {
    @Redirect(
        method = "isInBubbleColumn()Z",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"
        ),
        require = 0
    )
    private BlockState nephritis$skipDryBubbleColumn1201(Level lvl, BlockPos pos) {
        Entity self = (Entity) (Object) this;
        if (FluidCheckSkip.isEnabled() && ForeignMixinGuard.fluidSkipForeignMod() == null) {
            if (lvl != null && !lvl.isClientSide() && self instanceof EntitySectionCacheAccess home
                && (home.nephritis$getHomeSectionFlags(lvl, self.getBoundingBox()) & EntitySectionCacheAccess.FLAG_NO_FLUID) != 0) {
                return Blocks.AIR.defaultBlockState();
            }
            if (FluidCheckSkip.isBubbleColumnAbsent(self)) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        return lvl.getBlockState(pos);
    }
    //? }
//? } else {
/*public abstract class EntityFluidSkipMixin {
*///? }
    //? if forge {
    @Inject(
        method = "updateFluidHeightAndDoFluidPushing(Ljava/util/function/Predicate;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void nephritis$skipForgeFluidCheck(Predicate<FluidState> shouldUpdate, CallbackInfo ci) {
        if (nephritis$canSkipFluidCached()) {
            ci.cancel();
        }
    }
    //? } else if neoforge && <=1.21.8 {
    /*@Inject(
        method = "updateFluidHeightAndDoFluidPushing()V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void nephritis$skipNeoForgeFluidCheck(CallbackInfo ci) {
        if (nephritis$canSkipFluidCached()) {
            ci.cancel();
        }
    }
    *///? } else if neoforge && >=1.21.10 && <26.1 {
    /*@Inject(
        method = "updateFluidHeightAndDoFluidPushing(Z)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void nephritis$skipNeoForgeFluidCheck12111(boolean checkPhysics, CallbackInfo ci) {
        if (nephritis$canSkipFluidCached()) {
            ci.cancel();
        }
    }
    *///? }
}
