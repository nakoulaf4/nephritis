package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PathNavigationRegion.class)
public interface PathNavigationRegionAccessor {
    @Accessor("centerX")
    int nephritis$centerX();

    @Accessor("centerZ")
    int nephritis$centerZ();

    @Accessor("chunks")
    ChunkAccess[][] nephritis$chunks();
}
