package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.ColliderSkip;
import me.nakoulaf4.nephritis.entity.SupportingBlockFastPath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
//? if <1.21.4 {
import net.minecraft.util.profiling.ProfilerFiller;
import java.util.function.Supplier;
//? }
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.WritableLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Implements;
import org.spongepowered.asm.mixin.Interface;
import org.spongepowered.asm.mixin.Intrinsic;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;
import java.util.Optional;

@Mixin(value = ServerLevel.class, priority = 900)
@Implements({
    @Interface(iface = EntityGetter.class, prefix = "nephritis$", remap = Interface.Remap.ALL),
    @Interface(iface = CollisionGetter.class, prefix = "nephritisCol$", remap = Interface.Remap.ALL)
})
public abstract class EntityCollideSkipMixin extends Level {
    //? if >=1.21.4 {
    /*protected EntityCollideSkipMixin(
        WritableLevelData levelData,
        ResourceKey<Level> dimension,
        RegistryAccess registryAccess,
        Holder<DimensionType> dimensionType,
        boolean isClientSide,
        boolean isDebug,
        long biomeZoomSeed,
        int maxChainedNeighborUpdates
    ) {
        super(
            levelData,
            dimension,
            registryAccess,
            dimensionType,
            isClientSide,
            isDebug,
            biomeZoomSeed,
            maxChainedNeighborUpdates
        );
    }
    *///? } else {
    protected EntityCollideSkipMixin(
        WritableLevelData levelData,
        ResourceKey<Level> dimension,
        RegistryAccess registryAccess,
        Holder<DimensionType> dimensionType,
        Supplier<ProfilerFiller> profiler,
        boolean isClientSide,
        boolean isDebug,
        long biomeZoomSeed,
        int maxChainedNeighborUpdates
    ) {
        super(
            levelData,
            dimension,
            registryAccess,
            dimensionType,
            profiler,
            isClientSide,
            isDebug,
            biomeZoomSeed,
            maxChainedNeighborUpdates
        );
    }
    //? }

    @Intrinsic
    public List<VoxelShape> nephritis$getEntityCollisions(@Nullable Entity source, AABB box) {
        if (source != null && source.level() == (Object) this) {
            List<VoxelShape> fast = ColliderSkip.tryFastEntityCollisions((ServerLevel) (Object) this, source, box);
            if (fast != null) {
                return fast;
            }
        }
        return super.getEntityCollisions(source, box);
    }

    @Intrinsic
    public Optional<BlockPos> nephritisCol$findSupportingBlock(Entity entity, AABB box) {
        Optional<BlockPos> fast = SupportingBlockFastPath.find((ServerLevel) (Object) this, entity, box);
        if (fast != null) {
            return fast;
        }
        return super.findSupportingBlock(entity, box);
    }
}
