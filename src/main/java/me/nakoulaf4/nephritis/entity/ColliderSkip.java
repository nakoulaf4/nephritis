package me.nakoulaf4.nephritis.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
*///? } else {
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
//? }
import net.minecraft.world.phys.AABB;

public final class ColliderSkip {
    private static final String PROPERTY = "nephritis.entityquery.colliderskip";
    private static final boolean DEFAULT_ENABLED = true;
    private static volatile boolean enabled = readInitialState();

    private ColliderSkip() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean shouldSkip(Entity source, AABB collisionBox) {
        if (!enabled || source == null || collisionBox == null || source.level().isClientSide()) return false;
        if (!(source.level() instanceof ServerLevel level)) return false;
        //? if >=1.21.11 {
        /*if (source instanceof AbstractBoat || source instanceof AbstractMinecart) return false;
        *///? } else {
        if (source instanceof Boat || source instanceof AbstractMinecart) return false;
        //? }
        if (!EntityQueryIndex.isVanillaEntityClass(source.getClass())) return false;
        return EntityQueryIndex.isProvablyEmptyForCollision(level, source, collisionBox);
    }

    public static boolean isWorldFreeOfCollidables(ServerLevel level, Entity source) {
        if (!enabled || source == null || level == null) return false;
        //? if >=1.21.11 {
        /*if (source instanceof AbstractBoat || source instanceof AbstractMinecart) return false;
        *///? } else {
        if (source instanceof Boat || source instanceof AbstractMinecart) return false;
        //? }
        if (!EntityQueryIndex.isVanillaEntityClass(source.getClass())) return false;
        return EntityQueryIndex.hasNoCollidables(level);
    }

    private static boolean readInitialState() {
        String value = System.getProperty(PROPERTY);
        return value == null ? DEFAULT_ENABLED : Boolean.parseBoolean(value);
    }
}
