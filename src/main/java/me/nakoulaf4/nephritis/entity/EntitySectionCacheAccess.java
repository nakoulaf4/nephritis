package me.nakoulaf4.nephritis.entity;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

public interface EntitySectionCacheAccess {
    int FLAG_VALID = 1;
    int FLAG_NO_FLUID = 2;
    int FLAG_NO_CLIMBABLE = 4;
    int FLAG_NO_INSIDE = 8;
    int FLAG_NO_FIRE_LAVA = 16;
    int FLAG_UNIT_SPEED = 32;
    int FLAG_ALL_CLEAN = FLAG_VALID | FLAG_NO_FLUID | FLAG_NO_CLIMBABLE | FLAG_NO_INSIDE | FLAG_NO_FIRE_LAVA | FLAG_UNIT_SPEED;

    LevelChunk nephritis$getTickChunk(Level level, int cx, int cz);

    int nephritis$getHomeSectionFlags(Level level, AABB box);

    boolean nephritis$isPointNoClimbable(Level level, int bx, int by, int bz, long now);

    boolean nephritis$isInFluidFast();

    boolean nephritis$isHomeUnitSpeedFactor();
}
