package me.nakoulaf4.nephritis.soa;

import me.nakoulaf4.nephritis.entity.EntitySectionCacheAccess;
import me.nakoulaf4.nephritis.mixin.ServerLevelDragonPartsAccessor;
import me.nakoulaf4.nephritis.network.MobTrafficControl;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
*///? } else {
import net.minecraft.world.entity.boss.EnderDragonPart;
//? }
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.level.gamerules.GameRules;
*///? } elif >=1.21.4 {
/*import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.AbstractBoat;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.GameRules;
*///? } else {
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.GameRules;
//? }
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.entity.EntityTypeTest;

import java.util.List;
import java.util.function.Predicate;

/**
 * Multi-version abstraction isolating MC 1.20.1 - 26.1.2 field, rule, and package differences
 * from EntitySoAStore and the Rust SIMD core.
 */
public final class EntitySoAAdapter {
    //? if >=1.21.4 {
    /*public static final Class<?> BOAT_CLASS = AbstractBoat.class;
    *///? } else {
    public static final Class<?> BOAT_CLASS = Boat.class;
    //? }

    public static final Class<?> MINECART_CLASS = AbstractMinecart.class;
    public static final Class<?> VILLAGER_CLASS = AbstractVillager.class;
    public static final Class<?> PROJECTILE_CLASS = Projectile.class;

    private static final Class<?> FORGE_PART_ENTITY = findOptional(
        "net.minecraftforge.entity.PartEntity",
        "net.neoforged.neoforge.entity.PartEntity"
    );

    private EntitySoAAdapter() {}

    public static AABB boundingBox(Entity entity) {
        return entity.getBoundingBox();
    }

    public static Vec3 position(Entity entity) {
        return entity.position();
    }

    public static Vec3 velocity(Entity entity) {
        return entity.getDeltaMovement();
    }

    public static boolean onGround(Entity entity) {
        return entity.onGround();
    }

    public static int entityId(Entity entity) {
        return entity.getId();
    }

    public static boolean isInFluidFast(Entity entity) {
        return entity instanceof EntitySectionCacheAccess acc && acc.nephritis$isInFluidFast();
    }

    public static LivingEntity rawTarget(Mob mob) {
        return mob.getTarget();
    }

    public static boolean isLeashedFast(Mob mob) {
        //? if >=1.21.1 {
        /*return mob.getLeashData() != null;
        *///? } else {
        return mob.isLeashed();
        //? }
    }

    public static boolean levelRunsNormally(ServerLevel level) {
        //? if >=1.21.1 {
        /*return level.tickRateManager().runsNormally();
        *///? } else {
        return true;
        //? }
    }

    public static int maxEntityCramming(ServerLevel level) {
        //? if >=1.21.11 {
        /*return level.getGameRules().get(GameRules.MAX_ENTITY_CRAMMING);
        *///? } else {
        return level.getGameRules().getInt(GameRules.RULE_MAX_ENTITY_CRAMMING);
        //? }
    }

    public static void applyPacedPush(Mob mob, double dx, double dz, boolean pacePush) {
        boolean pace = pacePush && MobTrafficControl.shouldPaceMobPush(mob);
        //? if >=1.21.11 {
        /*boolean saved = pace && mob.needsSync;
        mob.push(dx, 0.0D, dz);
        if (pace) mob.needsSync = saved;
        *///? } else {
        boolean saved = pace && mob.hasImpulse;
        mob.push(dx, 0.0D, dz);
        if (pace) mob.hasImpulse = saved;
        //? }
    }

    public static void hurtCramming(Mob mob, ServerLevel level) {
        //? if >=1.21.4 {
        /*mob.hurtServer(level, level.damageSources().cramming(), 6.0F);
        *///? } else {
        mob.hurt(level.damageSources().cramming(), 6.0F);
        //? }
    }

    public static float followRangeSq(Entity entity) {
        if (entity instanceof Mob mob) {
            double r = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            if (Double.isFinite(r) && r > 0.0D) {
                return (float) (r * r);
            }
        }
        return 256.0f;
    }

    public static boolean isBoss(Class<?> type) {
        if (EnderDragon.class.isAssignableFrom(type) || WitherBoss.class.isAssignableFrom(type)) {
            return true;
        }
        if (type.getName().startsWith("net.minecraft.")) {
            return false;
        }
        for (Class<?> c = type; c != null && c != Object.class && c != Mob.class && c != LivingEntity.class && c != Entity.class; c = c.getSuperclass()) {
            try {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (ServerBossEvent.class.isAssignableFrom(f.getType())) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
                return true;
            }
        }
        return false;
    }

    public static boolean canBeCollidedWith(Entity entity) {
        //? if >=1.21.8 {
        /*return entity.canBeCollidedWith(null);
        *///? } else {
        return entity.canBeCollidedWith();
        //? }
    }

    public static boolean isMultipartClass(Class<?> type) {
        if (EnderDragon.class.isAssignableFrom(type) || EnderDragonPart.class.isAssignableFrom(type)) {
            return true;
        }
        return FORGE_PART_ENTITY != null && FORGE_PART_ENTITY.isAssignableFrom(type);
    }

    public static boolean isVehicleClass(Class<?> type) {
        return BOAT_CLASS.isAssignableFrom(type) || MINECART_CLASS.isAssignableFrom(type);
    }

    public static boolean hasPartEntities(ServerLevel level) {
        if (level == null) return false;
        //? if forge || (neoforge && <=1.21.1) {
        if (!level.getPartEntities().isEmpty()) return true;
        //? }
        var dragonParts = ((ServerLevelDragonPartsAccessor) level).nephritis$dragonParts();
        return dragonParts != null && !dragonParts.isEmpty();
    }

    public static final Entity[] EMPTY_PARTS = new Entity[0];

    public static Entity[] snapshotParts(ServerLevel level) {
        if (level == null) return EMPTY_PARTS;
        //? if forge || (neoforge && <=1.21.1) {
        var parts = level.getPartEntities();
        if (!parts.isEmpty()) {
            return parts.toArray(new Entity[parts.size()]);
        }
        //? }
        var dragonParts = ((ServerLevelDragonPartsAccessor) level).nephritis$dragonParts();
        if (dragonParts != null && !dragonParts.isEmpty()) {
            Entity[] arr = new Entity[dragonParts.size()];
            int n = 0;
            for (Object obj : dragonParts.values()) {
                if (obj instanceof Entity part) {
                    arr[n++] = part;
                }
            }
            return n == arr.length ? arr : java.util.Arrays.copyOf(arr, n);
        }
        return EMPTY_PARTS;
    }

    public static void appendMatchingParts(
        Entity[] parts, Entity except, AABB bounds, Predicate<? super Entity> predicate, List<Entity> out
    ) {
        int len = parts.length;
        if (len == 0) return;
        for (int i = 0; i < len; i++) {
            Entity part = parts[i];
            if (part == null || part == except || part.isRemoved()) continue;
            AABB pb = boundingBox(part);
            if (pb.minX < bounds.maxX && pb.maxX > bounds.minX
                && pb.minY < bounds.maxY && pb.maxY > bounds.minY
                && pb.minZ < bounds.maxZ && pb.maxZ > bounds.minZ
                && (predicate == null || predicate.test(part))) {
                out.add(part);
            }
        }
    }

    public static <T extends Entity> void appendMatchingPartsTyped(
        Entity[] parts, EntityTypeTest<Entity, T> typeTest, AABB bounds, Predicate<? super T> predicate, List<T> out
    ) {
        int len = parts.length;
        if (len == 0) return;
        for (int i = 0; i < len; i++) {
            Entity part = parts[i];
            if (part == null || part.isRemoved()) continue;
            AABB pb = boundingBox(part);
            if (pb.minX < bounds.maxX && pb.maxX > bounds.minX
                && pb.minY < bounds.maxY && pb.maxY > bounds.minY
                && pb.minZ < bounds.maxZ && pb.maxZ > bounds.minZ) {
                T cast = typeTest.tryCast(part);
                if (cast != null && (predicate == null || predicate.test(cast))) {
                    out.add(cast);
                }
            }
        }
    }

    public static String dimensionId(ServerLevel level) {
        //? if >=1.21.11 {
        /*return String.valueOf(level.dimension().identifier());
        *///? } else {
        return String.valueOf(level.dimension().location());
        //? }
    }

    private static Class<?> findOptional(String... names) {
        for (String name : names) {
            try {
                return Class.forName(name, false, EntitySoAAdapter.class.getClassLoader());
            } catch (Throwable ignored) {}
        }
        return null;
    }
}
