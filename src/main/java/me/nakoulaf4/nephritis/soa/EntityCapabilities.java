package me.nakoulaf4.nephritis.soa;

import me.nakoulaf4.nephritis.Nephritis;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Automatic, zero-hardcode entity class introspection and tier assignment (Step 2).
 *
 * Uses ClassValue<EntityCapabilities> (~1 ns lookup after first spawn) to classify any
 * vanilla or modded Entity class into:
 *  - Tier 0 (Full SoA Fast-Path): standard physics & AI, eligible for all 4 SoA phases.
 *  - Tier 1 (Partial SoA): custom modded tick/travel/AI/bosses with standard AABB & pushEntities;
 *    custom AI/tick untouched while spatial index, cramming, and NearestPlayer run in Rust SoA.
 *  - Tier 2 (Shadow Read-Only): multiparts, vehicles, contraptions, custom pushEntities/doPush,
 *    or foreign mixin targets; own tick untouched while coordinates & AABB mirror into SoA read-only.
 */
public final class EntityCapabilities {
    private static final AtomicInteger TIER0_CLASSES = new AtomicInteger();
    private static final AtomicInteger TIER1_CLASSES = new AtomicInteger();
    private static final AtomicInteger TIER2_CLASSES = new AtomicInteger();
    private static final AtomicInteger CIRCUIT_BREAKER_DOWNGRADES = new AtomicInteger();

    // Runtime obfuscation-safe method name sets (Mojang + SRG + Intermediary)
    private static final Set<String> PUSH_ENTITY_NAMES = Set.of("push", "m_7334_", "method_5697");
    private static final Set<String> PUSH_VEC_NAMES = Set.of("push", "m_5997_", "method_5762");
    private static final Set<String> DO_PUSH_NAMES = Set.of("doPush", "m_7324_", "method_6087");
    private static final Set<String> IS_PUSHABLE_NAMES = Set.of("isPushable", "m_6094_", "method_5810");
    private static final Set<String> PUSH_ENTITIES_NAMES = Set.of("pushEntities", "m_6138_", "method_6070");
    private static final Set<String> CHECK_DESPAWN_NAMES = Set.of("checkDespawn", "m_6043_", "method_5982");
    private static final Set<String> TICK_NAMES = Set.of("tick", "m_8119_", "method_5773");
    private static final Set<String> AI_STEP_NAMES = Set.of("aiStep", "m_8107_", "method_6007");
    private static final Set<String> CUSTOM_AI_STEP_NAMES = Set.of("customServerAiStep", "m_8024_", "method_5958");
    private static final Set<String> MULTIPART_NAMES = Set.of("isMultipartEntity", "getParts");

    private static final Class<?>[] NO_PARAMS = new Class<?>[0];
    private static final Class<?>[] ENTITY_PARAM = new Class<?>[] { Entity.class };
    private static final Class<?>[] THREE_DOUBLES = new Class<?>[] { double.class, double.class, double.class };
    private static final Class<?>[] MOVE_PARAMS = new Class<?>[] { MoverType.class, Vec3.class };
    private static final Class<?>[] TRAVEL_PARAMS = new Class<?>[] { Vec3.class };

    private static final ClassValue<EntityCapabilities> CACHE = new ClassValue<>() {
        @Override
        protected EntityCapabilities computeValue(Class<?> type) {
            return inspect(type);
        }
    };

    public final Class<?> entityClass;
    public final int typeMask;
    public final boolean isVanilla;
    public final boolean isMob;
    public final boolean isLiving;
    public final boolean isPlayer;
    public final boolean isMultipart;
    public final boolean isVehicle;
    public final boolean overridesPushEntities;
    public final boolean overridesDoPush;
    public final boolean overridesPushEntity;
    public final boolean overridesPushVec;
    public final boolean overridesIsPushable;
    public final boolean overridesMove;
    public final boolean overridesTravel;
    public final boolean overridesCheckDespawn;
    public final boolean overridesTickOrAi;
    public final boolean hasForeignSubclassMixin;
    public final int initialTier;

    private volatile int activeTier;
    private volatile boolean downgraded;
    private volatile String downgradeReason;

    private EntityCapabilities(
        Class<?> entityClass,
        int typeMask,
        boolean isVanilla,
        boolean isMob,
        boolean isLiving,
        boolean isPlayer,
        boolean isMultipart,
        boolean isVehicle,
        boolean overridesPushEntities,
        boolean overridesDoPush,
        boolean overridesPushEntity,
        boolean overridesPushVec,
        boolean overridesIsPushable,
        boolean overridesMove,
        boolean overridesTravel,
        boolean overridesCheckDespawn,
        boolean overridesTickOrAi,
        boolean hasForeignSubclassMixin,
        int initialTier
    ) {
        this.entityClass = entityClass;
        this.typeMask = typeMask;
        this.isVanilla = isVanilla;
        this.isMob = isMob;
        this.isLiving = isLiving;
        this.isPlayer = isPlayer;
        this.isMultipart = isMultipart;
        this.isVehicle = isVehicle;
        this.overridesPushEntities = overridesPushEntities;
        this.overridesDoPush = overridesDoPush;
        this.overridesPushEntity = overridesPushEntity;
        this.overridesPushVec = overridesPushVec;
        this.overridesIsPushable = overridesIsPushable;
        this.overridesMove = overridesMove;
        this.overridesTravel = overridesTravel;
        this.overridesCheckDespawn = overridesCheckDespawn;
        this.overridesTickOrAi = overridesTickOrAi;
        this.hasForeignSubclassMixin = hasForeignSubclassMixin;
        this.initialTier = initialTier;
        this.activeTier = initialTier;
    }

    public static EntityCapabilities of(Class<?> entityClass) {
        return CACHE.get(entityClass);
    }

    public static EntityCapabilities of(Entity entity) {
        return CACHE.get(entity.getClass());
    }

    public int tier() {
        return activeTier;
    }

    public boolean isDowngraded() {
        return downgraded;
    }

    public String downgradeReason() {
        return downgradeReason;
    }

    /**
     * Step 5 Runtime Circuit Breaker: permanently downgrades a misbehaving class to Tier 2
     * (Shadow Read-Only) with a single warning log, preventing crashes or desync.
     */
    public static void downgradeToShadow(Class<?> entityClass, String reason) {
        if (entityClass == null) return;
        EntityCapabilities cap = CACHE.get(entityClass);
        cap.downgrade(reason);
    }

    public void downgrade(String reason) {
        if (this.activeTier == EntitySoALayout.TIER_2_SHADOW && this.downgraded) {
            return;
        }
        synchronized (this) {
            if (this.downgraded) return;
            this.activeTier = EntitySoALayout.TIER_2_SHADOW;
            this.downgraded = true;
            this.downgradeReason = reason;
            CIRCUIT_BREAKER_DOWNGRADES.incrementAndGet();
            Nephritis.LOGGER.warn(
                "[Nephritis SoA Circuit Breaker] Downgraded {} to Tier 2 (Shadow Read-Only): {}",
                entityClass.getName(), reason
            );
        }
    }

    public static int tier0ClassCount() { return TIER0_CLASSES.get(); }
    public static int tier1ClassCount() { return TIER1_CLASSES.get(); }
    public static int tier2ClassCount() { return TIER2_CLASSES.get(); }
    public static int circuitBreakerDowngrades() { return CIRCUIT_BREAKER_DOWNGRADES.get(); }

    public static int requiredTypeMaskFor(Class<?> baseClass) {
        if (baseClass == null || baseClass == Entity.class) return 0;
        int m = 0;
        if (LivingEntity.class.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_LIVING;
        if (Mob.class.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_MOB;
        if (Player.class.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_PLAYER;
        if (ItemEntity.class.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_ITEM;
        if (EntitySoAAdapter.PROJECTILE_CLASS.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_PROJECTILE;
        if (Enemy.class.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_MONSTER;
        if (Animal.class.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_ANIMAL;
        if (EntitySoAAdapter.VILLAGER_CLASS.isAssignableFrom(baseClass)) m |= EntitySoALayout.TYPE_VILLAGER;
        if (!baseClass.getName().startsWith("net.minecraft.") && Entity.class.isAssignableFrom(baseClass)) {
            m |= EntitySoALayout.TYPE_MODDED;
        }
        return m;
    }

    private static EntityCapabilities inspect(Class<?> type) {
        boolean isVanilla = type.getName().startsWith("net.minecraft.");
        boolean isLiving = LivingEntity.class.isAssignableFrom(type);
        boolean isMob = Mob.class.isAssignableFrom(type);
        boolean isPlayer = Player.class.isAssignableFrom(type);
        boolean isItem = ItemEntity.class.isAssignableFrom(type);
        boolean isProjectile = EntitySoAAdapter.PROJECTILE_CLASS.isAssignableFrom(type);
        boolean isMultipart = EntitySoAAdapter.isMultipartClass(type);
        boolean isVehicle = EntitySoAAdapter.isVehicleClass(type);

        int typeMask = 0;
        if (isLiving) typeMask |= EntitySoALayout.TYPE_LIVING;
        if (isMob) typeMask |= EntitySoALayout.TYPE_MOB;
        if (isPlayer) typeMask |= EntitySoALayout.TYPE_PLAYER;
        if (isItem) typeMask |= EntitySoALayout.TYPE_ITEM;
        if (isProjectile) typeMask |= EntitySoALayout.TYPE_PROJECTILE;
        if (!isVanilla) typeMask |= EntitySoALayout.TYPE_MODDED;
        if (isMultipart) typeMask |= EntitySoALayout.TYPE_MULTIPART;
        if (isVehicle) typeMask |= EntitySoALayout.TYPE_VEHICLE;
        if (Enemy.class.isAssignableFrom(type)) typeMask |= EntitySoALayout.TYPE_MONSTER;
        if (Animal.class.isAssignableFrom(type)) typeMask |= EntitySoALayout.TYPE_ANIMAL;
        if (EntitySoAAdapter.VILLAGER_CLASS.isAssignableFrom(type)) typeMask |= EntitySoALayout.TYPE_VILLAGER;

        boolean overridesPushEntities = false;
        boolean overridesDoPush = false;
        boolean overridesPushEntity = false;
        boolean overridesPushVec = false;
        boolean overridesIsPushable = false;
        boolean overridesMove = false;
        boolean overridesTravel = false;
        boolean overridesCheckDespawn = false;
        boolean overridesTickOrAi = false;
        boolean overridesMultipartMethod = false;
        boolean hasForeignSubclassMixin = false;

        // Walk hierarchy strictly below Mob / LivingEntity / Entity base classes so
        // vanilla base methods and framework mixins on Entity/LivingEntity/Mob are not misclassified.
        for (Class<?> c = type; c != null && c != Object.class && c != Entity.class; c = c.getSuperclass()) {
            boolean isBaseVanilla = (c == LivingEntity.class || c == Mob.class);
            if (isBaseVanilla) continue;
            boolean isModdedClass = !c.getName().startsWith("net.minecraft.");

            Method[] methods;
            try {
                methods = c.getDeclaredMethods();
            } catch (Throwable t) {
                // Broken optional dependency on class introspection -> safest fallback is Tier 2
                hasForeignSubclassMixin = true;
                break;
            }
            for (Method m : methods) {
                String name = m.getName();
                Class<?>[] params = m.getParameterTypes();
                Class<?> ret = m.getReturnType();

                if (isForeignMixinMethod(name)) {
                    hasForeignSubclassMixin = true;
                }
                if (ret == void.class) {
                    if (params.length == 0) {
                        if (PUSH_ENTITIES_NAMES.contains(name)) overridesPushEntities = true;
                        else if (CHECK_DESPAWN_NAMES.contains(name)) overridesCheckDespawn = true;
                        else if (isModdedClass && (TICK_NAMES.contains(name) || AI_STEP_NAMES.contains(name)
                            || CUSTOM_AI_STEP_NAMES.contains(name))) {
                            overridesTickOrAi = true;
                        }
                    } else if (Arrays.equals(params, ENTITY_PARAM)) {
                        if (DO_PUSH_NAMES.contains(name)) overridesDoPush = true;
                        else if (PUSH_ENTITY_NAMES.contains(name)) overridesPushEntity = true;
                    } else if (Arrays.equals(params, THREE_DOUBLES)) {
                        if (PUSH_VEC_NAMES.contains(name)) overridesPushVec = true;
                    } else if (Arrays.equals(params, MOVE_PARAMS)) {
                        // Unique signature (MoverType, Vec3) -> void across all MC versions
                        overridesMove = true;
                    } else if (Arrays.equals(params, TRAVEL_PARAMS)) {
                        // Unique signature (Vec3) -> void on LivingEntity subclasses
                        if (isModdedClass || isLiving) overridesTravel = true;
                    }
                } else if (ret == boolean.class && params.length == 0) {
                    if (IS_PUSHABLE_NAMES.contains(name)) overridesIsPushable = true;
                    else if (MULTIPART_NAMES.contains(name)) overridesMultipartMethod = true;
                } else if (MULTIPART_NAMES.contains(name) && params.length == 0) {
                    overridesMultipartMethod = true;
                }
            }
        }

        if (overridesMultipartMethod) {
            isMultipart = true;
            typeMask |= EntitySoALayout.TYPE_MULTIPART;
        }

        // Assign Tier (0 = Full SoA, 1 = Partial SoA, 2 = Shadow Read-Only)
        int tier;
        if (!isMob
            || isMultipart
            || isVehicle
            || EntitySoAAdapter.isBoss(type)
            || Shulker.class.isAssignableFrom(type)
            || overridesPushEntities
            || overridesDoPush
            || overridesPushEntity
            || overridesMove
            || hasForeignSubclassMixin) {
            tier = EntitySoALayout.TIER_2_SHADOW;
        } else if (!isVanilla
            && (overridesTickOrAi || overridesTravel || overridesCheckDespawn
                || overridesIsPushable || overridesPushVec)) {
            // Tier 1 (Partial SoA): complex modded mobs/bosses with custom tick/travel/AI
            // but standard AABB & pushEntities -> keep custom AI/tick 100% untouched,
            // accelerate spatial index, cramming/pushing, and NearestPlayer via Rust SoA!
            tier = EntitySoALayout.TIER_1_PARTIAL;
        } else if (overridesCheckDespawn || overridesPushVec) {
            tier = EntitySoALayout.TIER_1_PARTIAL;
        } else {
            tier = EntitySoALayout.TIER_0_FULL;
        }

        switch (tier) {
            case EntitySoALayout.TIER_0_FULL -> TIER0_CLASSES.incrementAndGet();
            case EntitySoALayout.TIER_1_PARTIAL -> TIER1_CLASSES.incrementAndGet();
            default -> TIER2_CLASSES.incrementAndGet();
        }

        return new EntityCapabilities(
            type,
            typeMask,
            isVanilla,
            isMob,
            isLiving,
            isPlayer,
            isMultipart,
            isVehicle,
            overridesPushEntities,
            overridesDoPush,
            overridesPushEntity,
            overridesPushVec,
            overridesIsPushable,
            overridesMove,
            overridesTravel,
            overridesCheckDespawn,
            overridesTickOrAi,
            hasForeignSubclassMixin,
            tier
        );
    }

    private static boolean isForeignMixinMethod(String name) {
        if (name.contains("nephritis$") || name.contains("lithium$")) return false;
        return name.startsWith("handler$")
            || name.startsWith("redirect$")
            || name.startsWith("modify$")
            || name.startsWith("wrapOperation$")
            || name.startsWith("wrapWithCondition$");
    }
}
