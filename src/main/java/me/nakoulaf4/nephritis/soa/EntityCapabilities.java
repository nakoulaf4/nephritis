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
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Automatic, zero-hardcode entity class introspection and granular capability assignment (Step 2).
 *
 * Uses ClassValue<EntityCapabilities> (~1 ns lookup after first spawn) to classify any
 * vanilla or modded Entity class into:
 *  - Tier 0 (Full SoA Fast-Path): standard pushEntities & serverAiStep (including modded mobs that
 *    only override tick()/aiStep()/isPushable()/push(3d) for animations or cooldowns); eligible for
 *    all 4 SoA phases with instant-wake Adaptive Sleep on serverAiStep only.
 *  - Tier 1 (Partial SoA): modded mobs/single-part bosses with custom customServerAiStep, custom
 *    move/travel, or ServerBossEvent; custom AI/tick untouched while Phase 1/2/3 run in Rust SoA.
 *  - Tier 2 (Shadow Read-Only): non-mobs, multiparts, vehicles, shulkers, or custom pushEntities/doPush;
 *    own tick untouched while coordinates & AABB mirror into SoA read-only (Phase 2 & eligible Phase 3).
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
    private static final Set<String> CAN_BE_COLLIDED_WITH_NAMES = Set.of("canBeCollidedWith", "m_5829_", "method_30948");
    private static final Set<String> CAN_COLLIDE_WITH_NAMES = Set.of("canCollideWith", "m_7337_", "method_30949");

    private static final String[] SAFE_MIXIN_TOKENS = {
        "nephritis$", "lithium$", "moonrise$", "modernfix$", "ferritecore$",
        "neoforge$", "forge$", "fabric$", "spark$", "c2me$", "vmp$", "canary$"
    };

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

    private static final ClassValue<Integer> REQUIRED_MASK_CACHE = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> baseClass) {
            if (baseClass == Entity.class) return 0;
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
    };

    public final Class<?> entityClass;
    public final int typeMask;
    public final boolean isVanilla;
    public final boolean isMob;
    public final boolean isLiving;
    public final boolean isPlayer;
    public final boolean isMultipart;
    public final boolean isVehicle;
    public final boolean isShulker;
    public final boolean isBoss;
    public final boolean isCollidableCandidate;
    public final boolean overridesPushEntities;
    public final boolean overridesDoPush;
    public final boolean overridesPushEntity;
    public final boolean overridesPushVec;
    public final boolean overridesIsPushable;
    public final boolean overridesMove;
    public final boolean overridesTravel;
    public final boolean overridesCheckDespawn;
    public final boolean overridesTickOrAi;
    public final boolean overridesCustomAiStep;
    public final boolean overridesCanBeCollidedWith;
    public final boolean overridesCanCollideWith;
    public final boolean hasForeignPushMixin;
    public final boolean hasForeignAiMixin;
    public final boolean hasForeignDespawnMixin;
    public final boolean canNearestPlayer;
    public final int initialTier;

    private volatile boolean canFastPush;
    private volatile boolean canAdaptiveSleep;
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
        boolean isShulker,
        boolean isBoss,
        boolean isCollidableCandidate,
        boolean overridesPushEntities,
        boolean overridesDoPush,
        boolean overridesPushEntity,
        boolean overridesPushVec,
        boolean overridesIsPushable,
        boolean overridesMove,
        boolean overridesTravel,
        boolean overridesCheckDespawn,
        boolean overridesTickOrAi,
        boolean overridesCustomAiStep,
        boolean overridesCanBeCollidedWith,
        boolean overridesCanCollideWith,
        boolean hasForeignPushMixin,
        boolean hasForeignAiMixin,
        boolean hasForeignDespawnMixin,
        boolean canFastPush,
        boolean canNearestPlayer,
        boolean canAdaptiveSleep,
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
        this.isShulker = isShulker;
        this.isBoss = isBoss;
        this.isCollidableCandidate = isCollidableCandidate;
        this.overridesPushEntities = overridesPushEntities;
        this.overridesDoPush = overridesDoPush;
        this.overridesPushEntity = overridesPushEntity;
        this.overridesPushVec = overridesPushVec;
        this.overridesIsPushable = overridesIsPushable;
        this.overridesMove = overridesMove;
        this.overridesTravel = overridesTravel;
        this.overridesCheckDespawn = overridesCheckDespawn;
        this.overridesTickOrAi = overridesTickOrAi;
        this.overridesCustomAiStep = overridesCustomAiStep;
        this.overridesCanBeCollidedWith = overridesCanBeCollidedWith;
        this.overridesCanCollideWith = overridesCanCollideWith;
        this.hasForeignPushMixin = hasForeignPushMixin;
        this.hasForeignAiMixin = hasForeignAiMixin;
        this.hasForeignDespawnMixin = hasForeignDespawnMixin;
        this.canFastPush = canFastPush;
        this.canNearestPlayer = canNearestPlayer;
        this.canAdaptiveSleep = canAdaptiveSleep;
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

    public boolean canFastPush() {
        return canFastPush;
    }

    public boolean canAdaptiveSleep() {
        return canAdaptiveSleep;
    }

    public boolean isDowngraded() {
        return downgraded;
    }

    public String downgradeReason() {
        return downgradeReason;
    }

    /**
     * Step 5 Soft Circuit Breaker: steps down Tier 0 -> Tier 1 (disables Adaptive Sleep only,
     * keeping Phase 1/2/3 intact).
     */
    public void downgradeSleep(String reason) {
        if (!this.canAdaptiveSleep) return;
        synchronized (this) {
            if (!this.canAdaptiveSleep) return;
            this.canAdaptiveSleep = false;
            if (this.activeTier == EntitySoALayout.TIER_0_FULL) {
                this.activeTier = EntitySoALayout.TIER_1_PARTIAL;
            }
            this.downgraded = true;
            this.downgradeReason = reason;
            CIRCUIT_BREAKER_DOWNGRADES.incrementAndGet();
            Nephritis.LOGGER.warn(
                "[Nephritis SoA Circuit Breaker] Stepped down {} to Tier 1 (sleep disabled): {}",
                entityClass.getName(), reason
            );
        }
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
            if (this.activeTier == EntitySoALayout.TIER_2_SHADOW && this.downgraded) return;
            this.canFastPush = false;
            this.canAdaptiveSleep = false;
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
        return REQUIRED_MASK_CACHE.get(baseClass);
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
        boolean isShulker = Shulker.class.isAssignableFrom(type);
        boolean isBoss = EntitySoAAdapter.isBoss(type);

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
        boolean overridesCustomAiStep = false;
        boolean overridesMultipartMethod = false;
        boolean overridesCanBeCollidedWith = false;
        boolean overridesCanCollideWith = false;
        boolean hasForeignPushMixin = false;
        boolean hasForeignAiMixin = false;
        boolean hasForeignDespawnMixin = false;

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
                hasForeignPushMixin = true;
                hasForeignAiMixin = true;
                hasForeignDespawnMixin = true;
                break;
            }
            for (Method m : methods) {
                String name = m.getName();
                Class<?>[] params = m.getParameterTypes();
                Class<?> ret = m.getReturnType();

                if (isForeignMixinMethod(name)) {
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (lower.contains("push") || lower.contains("cram") || lower.contains("collid")) {
                        hasForeignPushMixin = true;
                    }
                    if (lower.contains("aistep") || lower.contains("serverai") || lower.contains("goal") || lower.contains("brain")) {
                        hasForeignAiMixin = true;
                    }
                    if (lower.contains("despawn")) {
                        hasForeignDespawnMixin = true;
                    }
                }
                if (ret == void.class) {
                    if (params.length == 0) {
                        if (PUSH_ENTITIES_NAMES.contains(name)) overridesPushEntities = true;
                        else if (CHECK_DESPAWN_NAMES.contains(name)) overridesCheckDespawn = true;
                        else if (isModdedClass) {
                            if (CUSTOM_AI_STEP_NAMES.contains(name)) {
                                overridesCustomAiStep = true;
                                overridesTickOrAi = true;
                            } else if (TICK_NAMES.contains(name) || AI_STEP_NAMES.contains(name)) {
                                overridesTickOrAi = true;
                            }
                        }
                    } else if (Arrays.equals(params, ENTITY_PARAM)) {
                        if (DO_PUSH_NAMES.contains(name)) overridesDoPush = true;
                        else if (PUSH_ENTITY_NAMES.contains(name)) overridesPushEntity = true;
                    } else if (Arrays.equals(params, THREE_DOUBLES)) {
                        if (PUSH_VEC_NAMES.contains(name)) overridesPushVec = true;
                    } else if (Arrays.equals(params, MOVE_PARAMS)) {
                        overridesMove = true;
                    } else if (Arrays.equals(params, TRAVEL_PARAMS)) {
                        if (isModdedClass || isLiving) overridesTravel = true;
                    }
                } else if (ret == boolean.class) {
                    if (params.length == 0) {
                        if (IS_PUSHABLE_NAMES.contains(name)) overridesIsPushable = true;
                        else if (MULTIPART_NAMES.contains(name)) overridesMultipartMethod = true;
                        else if (CAN_BE_COLLIDED_WITH_NAMES.contains(name)) overridesCanBeCollidedWith = true;
                    } else if (Arrays.equals(params, ENTITY_PARAM)) {
                        if (CAN_BE_COLLIDED_WITH_NAMES.contains(name)) overridesCanBeCollidedWith = true;
                        else if (CAN_COLLIDE_WITH_NAMES.contains(name)) overridesCanCollideWith = true;
                    }
                } else if (MULTIPART_NAMES.contains(name) && params.length == 0) {
                    overridesMultipartMethod = true;
                }
            }
        }

        if (overridesMultipartMethod) {
            isMultipart = true;
            typeMask |= EntitySoALayout.TYPE_MULTIPART;
        }

        boolean isCollidableCandidate = isVehicle || isShulker || overridesCanBeCollidedWith;

        // Granular per-phase capabilities:
        // - Phase 1 (pushEntities/cramming): safe whenever pushEntities/doPush/push(Entity) are standard
        //   (even if move/travel/tick/aiStep/isPushable/push(3d) are overridden or entity is a single-part boss!).
        boolean canFastPush = isMob
            && !isMultipart
            && !isVehicle
            && !isShulker
            && !overridesPushEntities
            && !overridesDoPush
            && !overridesPushEntity
            && !hasForeignPushMixin;

        // - Phase 3 (NearestPlayer): read-only player distance lookup, safe for any mob without custom checkDespawn.
        boolean canNearestPlayer = isMob && !overridesCheckDespawn && !hasForeignDespawnMixin;

        // - Phase 4 (Adaptive Sleep on Mob.serverAiStep only): safe for non-boss mobs without custom customServerAiStep
        //   or custom move/travel (modded mobs that only override tick/aiStep for animations/cooldowns stay eligible for Tier 0!).
        boolean canAdaptiveSleep = canFastPush
            && !isBoss
            && !overridesCustomAiStep
            && !overridesMove
            && !hasForeignAiMixin;

        int tier;
        if (canFastPush && canAdaptiveSleep) {
            tier = EntitySoALayout.TIER_0_FULL;
        } else if (canFastPush) {
            tier = EntitySoALayout.TIER_1_PARTIAL;
        } else {
            tier = EntitySoALayout.TIER_2_SHADOW;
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
            isShulker,
            isBoss,
            isCollidableCandidate,
            overridesPushEntities,
            overridesDoPush,
            overridesPushEntity,
            overridesPushVec,
            overridesIsPushable,
            overridesMove,
            overridesTravel,
            overridesCheckDespawn,
            overridesTickOrAi,
            overridesCustomAiStep,
            overridesCanBeCollidedWith,
            overridesCanCollideWith,
            hasForeignPushMixin,
            hasForeignAiMixin,
            hasForeignDespawnMixin,
            canFastPush,
            canNearestPlayer,
            canAdaptiveSleep,
            tier
        );
    }

    private static boolean isForeignMixinMethod(String name) {
        for (String safe : SAFE_MIXIN_TOKENS) {
            if (name.contains(safe)) return false;
        }
        return name.startsWith("handler$")
            || name.startsWith("redirect$")
            || name.startsWith("modify$")
            || name.startsWith("wrapOperation$")
            || name.startsWith("wrapWithCondition$");
    }
}
