package me.nakoulaf4.nephritis.entity;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

public interface NearestVisibleFastAccess {
    LivingEntity nephritis$findClosestOfType(EntityType<?> type, LivingEntity origin, double maxDistSq);
}
