package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import me.nakoulaf4.nephritis.world.SectionBlockMeta;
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

    @Unique
    private volatile byte nephritis$insideEffectState = SectionBlockMeta.META_UNKNOWN;

    @Unique
    private volatile byte nephritis$fireLavaState = SectionBlockMeta.META_UNKNOWN;

    @Unique
    private volatile byte nephritis$colliderState = SectionBlockMeta.META_UNKNOWN;

    @Unique
    private volatile byte nephritis$climbableState = SectionBlockMeta.META_UNKNOWN;

    @Unique
    private volatile byte nephritis$unitSpeedState = SectionBlockMeta.META_UNKNOWN;

    @Unique
    private int nephritis$nonAirYMask;

    @Unique
    private int nephritis$nonAirYMaskVer = -1;

    @Unique
    private long[] nephritis$nonAirBits;

    @Unique
    private int nephritis$nonAirBitsVer = -1;

    @Override
    public int nephritis$getWriteVersion() {
        return this.nephritis$writeVersion;
    }

    @Override
    public byte nephritis$getInsideEffectState() {
        byte v = this.nephritis$insideEffectState;
        if (v != SectionBlockMeta.META_UNKNOWN) return v;
        v = this.states.maybeHas(SectionBlockMeta.HAS_INSIDE_EFFECT)
            ? SectionBlockMeta.META_PRESENT
            : SectionBlockMeta.META_NONE;
        this.nephritis$insideEffectState = v;
        return v;
    }

    @Override
    public byte nephritis$getFireLavaState() {
        byte v = this.nephritis$fireLavaState;
        if (v != SectionBlockMeta.META_UNKNOWN) return v;
        v = this.states.maybeHas(SectionBlockMeta.HAS_FIRE_OR_LAVA)
            ? SectionBlockMeta.META_PRESENT
            : SectionBlockMeta.META_NONE;
        this.nephritis$fireLavaState = v;
        return v;
    }

    @Override
    public byte nephritis$getColliderState() {
        byte v = this.nephritis$colliderState;
        if (v != SectionBlockMeta.META_UNKNOWN) return v;
        v = this.states.maybeHas(SectionBlockMeta.HAS_EXPLOSION_COLLIDER)
            ? SectionBlockMeta.META_PRESENT
            : SectionBlockMeta.META_NONE;
        this.nephritis$colliderState = v;
        return v;
    }

    @Override
    public byte nephritis$getClimbableState() {
        byte v = this.nephritis$climbableState;
        if (v != SectionBlockMeta.META_UNKNOWN) return v;
        v = this.states.maybeHas(SectionBlockMeta.HAS_CLIMBABLE)
            ? SectionBlockMeta.META_PRESENT
            : SectionBlockMeta.META_NONE;
        this.nephritis$climbableState = v;
        return v;
    }

    @Override
    public byte nephritis$getUnitSpeedState() {
        byte v = this.nephritis$unitSpeedState;
        if (v != SectionBlockMeta.META_UNKNOWN) return v;
        v = this.states.maybeHas(SectionBlockMeta.HAS_NON_UNIT_SPEED)
            ? SectionBlockMeta.META_PRESENT
            : SectionBlockMeta.META_NONE;
        this.nephritis$unitSpeedState = v;
        return v;
    }

    @Override
    public int nephritis$getNonAirYMask() {
        int ver = this.nephritis$writeVersion;
        if (this.nephritis$nonAirYMaskVer == ver) {
            return this.nephritis$nonAirYMask;
        }
        PalettedContainer<BlockState> st = this.states;
        int mask = 0;
        for (int ly = 0; ly < 16; ly++) {
            layerLoop:
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    if (!st.get(lx, ly, lz).isAir()) {
                        mask |= (1 << ly);
                        break layerLoop;
                    }
                }
            }
        }
        this.nephritis$nonAirYMask = mask;
        this.nephritis$nonAirYMaskVer = ver;
        return mask;
    }

    @Override
    public long[] nephritis$getNonAirBits() {
        int ver = this.nephritis$writeVersion;
        long[] bits = this.nephritis$nonAirBits;
        if (bits != null && this.nephritis$nonAirBitsVer == ver) {
            return bits;
        }
        if (bits == null) {
            bits = new long[64];
            this.nephritis$nonAirBits = bits;
        } else {
            java.util.Arrays.fill(bits, 0L);
        }
        PalettedContainer<BlockState> st = this.states;
        int yMask = 0;
        for (int ly = 0; ly < 16; ly++) {
            int yBase = ly << 8;
            boolean anyY = false;
            for (int lz = 0; lz < 16; lz++) {
                int yzBase = yBase | (lz << 4);
                int wordIdx = yzBase >>> 6;
                int shiftBase = yzBase & 63;
                long word = bits[wordIdx];
                for (int lx = 0; lx < 16; lx++) {
                    if (!st.get(lx, ly, lz).isAir()) {
                        word |= (1L << (shiftBase + lx));
                        anyY = true;
                    }
                }
                bits[wordIdx] = word;
            }
            if (anyY) yMask |= (1 << ly);
        }
        this.nephritis$nonAirYMask = yMask;
        this.nephritis$nonAirYMaskVer = ver;
        this.nephritis$nonAirBitsVer = ver;
        return bits;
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
        byte ins = nephritis$insideEffectState;
        if (ins == SectionBlockMeta.META_NONE) {
            if (SectionBlockMeta.hasInsideEffect(state)) {
                nephritis$insideEffectState = SectionBlockMeta.META_PRESENT;
            }
        } else if (ins == SectionBlockMeta.META_PRESENT) {
            if (oldState != null && SectionBlockMeta.hasInsideEffect(oldState)) {
                nephritis$insideEffectState = SectionBlockMeta.META_UNKNOWN;
            }
        }
        byte fl = nephritis$fireLavaState;
        if (fl == SectionBlockMeta.META_NONE) {
            if (SectionBlockMeta.isFireOrLava(state)) {
                nephritis$fireLavaState = SectionBlockMeta.META_PRESENT;
            }
        } else if (fl == SectionBlockMeta.META_PRESENT) {
            if (oldState != null && SectionBlockMeta.isFireOrLava(oldState)) {
                nephritis$fireLavaState = SectionBlockMeta.META_UNKNOWN;
            }
        }
        byte col = nephritis$colliderState;
        if (col == SectionBlockMeta.META_NONE) {
            if (SectionBlockMeta.isExplosionCollider(state)) {
                nephritis$colliderState = SectionBlockMeta.META_PRESENT;
            }
        } else if (col == SectionBlockMeta.META_PRESENT) {
            if (oldState != null && SectionBlockMeta.isExplosionCollider(oldState)) {
                nephritis$colliderState = SectionBlockMeta.META_UNKNOWN;
            }
        }
        byte clm = nephritis$climbableState;
        if (clm == SectionBlockMeta.META_NONE) {
            if (SectionBlockMeta.isClimbableCandidate(state)) {
                nephritis$climbableState = SectionBlockMeta.META_PRESENT;
            }
        } else if (clm == SectionBlockMeta.META_PRESENT) {
            if (oldState != null && SectionBlockMeta.isClimbableCandidate(oldState)) {
                nephritis$climbableState = SectionBlockMeta.META_UNKNOWN;
            }
        }
        byte spd = nephritis$unitSpeedState;
        if (spd == SectionBlockMeta.META_NONE) {
            if (SectionBlockMeta.isNonUnitSpeed(state)) {
                nephritis$unitSpeedState = SectionBlockMeta.META_PRESENT;
            }
        } else if (spd == SectionBlockMeta.META_PRESENT) {
            if (oldState != null && SectionBlockMeta.isNonUnitSpeed(oldState)) {
                nephritis$unitSpeedState = SectionBlockMeta.META_UNKNOWN;
            }
        }
    }

    @Inject(method = "recalcBlockCounts()V", at = @At("TAIL"))
    private void nephritis$invalidateMetaOnRecalc(CallbackInfo ci) {
        nephritis$hazardState = PathTypeFastAccess.HAZARD_UNKNOWN;
        nephritis$overhangState = PathTypeFastAccess.OVERHANG_UNKNOWN;
        nephritis$insideEffectState = SectionBlockMeta.META_UNKNOWN;
        nephritis$fireLavaState = SectionBlockMeta.META_UNKNOWN;
        nephritis$colliderState = SectionBlockMeta.META_UNKNOWN;
        nephritis$climbableState = SectionBlockMeta.META_UNKNOWN;
        nephritis$unitSpeedState = SectionBlockMeta.META_UNKNOWN;
        int nextVer = this.nephritis$writeVersion + 1;
        this.nephritis$writeVersion = nextVer <= 0 ? 1 : nextVer;
    }

    @Inject(method = "read(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("TAIL"))
    private void nephritis$invalidateMetaOnRead(FriendlyByteBuf buf, CallbackInfo ci) {
        nephritis$hazardState = PathTypeFastAccess.HAZARD_UNKNOWN;
        nephritis$overhangState = PathTypeFastAccess.OVERHANG_UNKNOWN;
        nephritis$insideEffectState = SectionBlockMeta.META_UNKNOWN;
        nephritis$fireLavaState = SectionBlockMeta.META_UNKNOWN;
        nephritis$colliderState = SectionBlockMeta.META_UNKNOWN;
        nephritis$climbableState = SectionBlockMeta.META_UNKNOWN;
        nephritis$unitSpeedState = SectionBlockMeta.META_UNKNOWN;
        int nextVer = this.nephritis$writeVersion + 1;
        this.nephritis$writeVersion = nextVer <= 0 ? 1 : nextVer;
    }
}
