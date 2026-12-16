package me.nakoulaf4.nephritis.mixin;

//? if <26.1 {
import me.nakoulaf4.nephritis.entity.FluidSectionAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionFluidMixin implements FluidSectionAccess {
    @Unique
    private static final Predicate<BlockState> NEPHRITIS_HAS_FLUID = state -> !state.getFluidState().isEmpty();

    @Shadow @Final private PalettedContainer<BlockState> states;

    @Unique
    private volatile short nephritis$fluidCount = -1;

    @Override
    public boolean nephritis$hasAnyFluid() {
        short c = nephritis$fluidCount;
        if (c >= 0) {
            return c > 0;
        }
        if (!this.states.maybeHas(NEPHRITIS_HAS_FLUID)) {
            nephritis$fluidCount = 0;
            return false;
        }
        int[] total = new int[1];
        this.states.count((state, count) -> {
            if (!state.getFluidState().isEmpty()) {
                total[0] += count;
            }
        });
        int clamped = Math.min(Short.MAX_VALUE, total[0]);
        nephritis$fluidCount = (short) clamped;
        return clamped > 0;
    }

    @Inject(
        method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN")
    )
    private void nephritis$trackFluidSet(int x, int y, int z, BlockState state, boolean lock,
                                         CallbackInfoReturnable<BlockState> cir) {
        short c = nephritis$fluidCount;
        if (c < 0) return;
        BlockState oldState = cir.getReturnValue();
        int delta = 0;
        if (oldState != null && !oldState.getFluidState().isEmpty()) delta--;
        if (state != null && !state.getFluidState().isEmpty()) delta++;
        if (delta != 0) {
            int next = c + delta;
            nephritis$fluidCount = (short) Math.max(0, Math.min(Short.MAX_VALUE, next));
        }
    }

    @Inject(method = "recalcBlockCounts()V", at = @At("TAIL"))
    private void nephritis$invalidateFluidOnRecalc(CallbackInfo ci) {
        nephritis$fluidCount = -1;
    }

    @Inject(method = "read(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("TAIL"))
    private void nephritis$invalidateFluidOnRead(FriendlyByteBuf buf, CallbackInfo ci) {
        nephritis$fluidCount = -1;
    }
}
//? } else {
/*public abstract class LevelChunkSectionFluidMixin {
}
*///? }
