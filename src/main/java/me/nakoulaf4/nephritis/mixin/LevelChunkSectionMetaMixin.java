package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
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

@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMetaMixin implements PathTypeFastAccess.SectionPathMetaAccess {
    @Shadow @Final private PalettedContainer<BlockState> states;

    @Unique
    private volatile byte nephritis$hazardState = PathTypeFastAccess.HAZARD_UNKNOWN;

    @Unique
    private volatile byte nephritis$overhangState = PathTypeFastAccess.OVERHANG_UNKNOWN;

    @Unique
    private volatile int nephritis$writeVersion = 1;

    @Override
    public int nephritis$getWriteVersion() {
        return this.nephritis$writeVersion;
    }

    @Override
    public byte nephritis$getHazardState() {
        byte h = nephritis$hazardState;
        if (h != PathTypeFastAccess.HAZARD_UNKNOWN) return h;
        h = this.states.maybeHas(PathTypeFastAccess.HAS_NEIGHBOR_MODIFIER)
            ? PathTypeFastAccess.HAZARD_PRESENT
            : PathTypeFastAccess.HAZARD_CLEAN;
        nephritis$hazardState = h;
        return h;
    }

    @Override
    public byte nephritis$getOverhangState() {
        byte o = nephritis$overhangState;
        if (o != PathTypeFastAccess.OVERHANG_UNKNOWN) return o;
        if (!this.states.maybeHas(PathTypeFastAccess.HAS_ANY_OVERHANG)) {
            o = PathTypeFastAccess.OVERHANG_NONE;
        } else if (this.states.maybeHas(PathTypeFastAccess.HAS_GENERAL_OVERHANG)) {
            o = PathTypeFastAccess.OVERHANG_GENERAL;
        } else {
            o = PathTypeFastAccess.OVERHANG_UPWARD_ONLY;
        }
        nephritis$overhangState = o;
        return o;
    }

    @Inject(
        method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN")
    )
    private void nephritis$invalidateMetaOnSet(int x, int y, int z, BlockState state, boolean lock,
                                               CallbackInfoReturnable<BlockState> cir) {
        BlockState oldState = cir.getReturnValue();
        if (oldState == state) return;
        int nextVer = this.nephritis$writeVersion + 1;
        this.nephritis$writeVersion = nextVer <= 0 ? 1 : nextVer;
        byte h = nephritis$hazardState;
        if (h == PathTypeFastAccess.HAZARD_CLEAN) {
            if (PathTypeFastAccess.isNeighborModifierBlock(state)) {
                nephritis$hazardState = PathTypeFastAccess.HAZARD_PRESENT;
            }
        } else if (h == PathTypeFastAccess.HAZARD_PRESENT) {
            if (PathTypeFastAccess.isNeighborModifierBlock(oldState)) {
                nephritis$hazardState = PathTypeFastAccess.HAZARD_UNKNOWN;
            }
        }
        byte o = nephritis$overhangState;
        if (o != PathTypeFastAccess.OVERHANG_UNKNOWN) {
            if (PathTypeFastAccess.HAS_ANY_OVERHANG.test(state) || (oldState != null && PathTypeFastAccess.HAS_ANY_OVERHANG.test(oldState))) {
                nephritis$overhangState = PathTypeFastAccess.OVERHANG_UNKNOWN;
            }
        }
    }

    @Inject(method = "recalcBlockCounts()V", at = @At("TAIL"))
    private void nephritis$invalidateMetaOnRecalc(CallbackInfo ci) {
        nephritis$hazardState = PathTypeFastAccess.HAZARD_UNKNOWN;
        nephritis$overhangState = PathTypeFastAccess.OVERHANG_UNKNOWN;
        int nextVer = this.nephritis$writeVersion + 1;
        this.nephritis$writeVersion = nextVer <= 0 ? 1 : nextVer;
    }

    @Inject(method = "read(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("TAIL"))
    private void nephritis$invalidateMetaOnRead(FriendlyByteBuf buf, CallbackInfo ci) {
        nephritis$hazardState = PathTypeFastAccess.HAZARD_UNKNOWN;
        nephritis$overhangState = PathTypeFastAccess.OVERHANG_UNKNOWN;
        int nextVer = this.nephritis$writeVersion + 1;
        this.nephritis$writeVersion = nextVer <= 0 ? 1 : nextVer;
    }
}
