package me.nakoulaf4.nephritis.world;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

public final class BlockStateDryAccess {
    private BlockStateDryAccess() {}

    public static boolean isDryFluid(FluidState fs) {
        return fs == Fluids.EMPTY.defaultFluidState();
    }

    public static boolean isDry(BlockState state) {
        return state == null || state.getFluidState() == Fluids.EMPTY.defaultFluidState();
    }
}
