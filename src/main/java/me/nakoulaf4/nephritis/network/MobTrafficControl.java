package me.nakoulaf4.nephritis.network;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * Clean-room opt-in crowded-mob network traffic reducers (disabled by default).
 * Never affects players, ridden/gliding mobs, damage knockback, jumps, falls,
 * stops, velocity-dependent visual mobs, or third-party modded mob classes.
 */
public final class MobTrafficControl {
    private static final double VERTICAL_IMMEDIATE_THRESHOLD = 0.08;
    private static final Set<String> EXCLUDED_MOBS = Set.of(
        "Bee", "Dolphin", "Squid", "GlowSquid", "Wolf", "IronGolem",
        "Guardian", "ElderGuardian", "Breeze", "Nautilus",
        "EnderDragon", "WitherBoss"
    );

    private static final ClassValue<Boolean> ELIGIBLE_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!Mob.class.isAssignableFrom(type)) return Boolean.FALSE;
            if (!type.getName().startsWith("net.minecraft.")) return Boolean.FALSE;
            for (Class<?> c = type; c != null && c != Mob.class; c = c.getSuperclass()) {
                if (EXCLUDED_MOBS.contains(c.getSimpleName())) return Boolean.FALSE;
            }
            return Boolean.TRUE;
        }
    };

    private MobTrafficControl() {}

    public static boolean isEligibleMob(Entity entity) {
        if (entity == null || entity instanceof Player) return false;
        if (!ELIGIBLE_CLASS.get(entity.getClass())) return false;
        if (entity.isVehicle() || entity.isPassenger()) return false;
        return !((Mob) entity).isFallFlying();
    }

    /**
     * Decide whether an ordinary mob's routine velocity packet should be sent now.
     * Always sends immediately for jumps, falls, stops, hurt knockback, or interval expiry.
     */
    public static boolean shouldSendVelocity(Entity entity, Vec3 velocity, int tickCount, int lastSentTick, int interval) {
        if (entity.hurtMarked || !isEligibleMob(entity)) return true;
        if (velocity.lengthSqr() == 0.0) return true;
        if (Math.abs(velocity.y) > VERTICAL_IMMEDIATE_THRESHOLD) return true;
        if (lastSentTick < 0 || tickCount - lastSentTick >= interval) return true;
        NetworkMetrics.recordMobVelocityThinned();
        return false;
    }

    public static boolean shouldPacePush(Entity self, Entity other) {
        if (self == null || other == null) return false;
        if (isEligibleMob(self) && isEligibleMob(other)) {
            NetworkMetrics.recordMobPushPaced();
            return true;
        }
        return false;
    }

    public static boolean shouldPaceMobPush(Entity mob) {
        if (isEligibleMob(mob)) {
            NetworkMetrics.recordMobPushPaced();
            return true;
        }
        return false;
    }
}
