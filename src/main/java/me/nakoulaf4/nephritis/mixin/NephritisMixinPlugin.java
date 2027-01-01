package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.explosion.ExplosionLithiumBridge;
import me.nakoulaf4.nephritis.compat.ForeignMixinGuard;
import me.nakoulaf4.nephritis.network.NetworkOptions;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class NephritisMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("NephritisMixinPlugin");
    private static final String COMPAT_PROPERTY = "nephritis.compat.lithium";

    private static final Set<String> KNOWN_LITHIUM_MOD_IDS = Set.of(
        "harium",
        "radium",
        "canary",
        "lithium",
        "roadrunner",
        "plutonium",
        "barium",
        "cesium"
    );

    private static final String[] LITHIUM_MIXIN_CONFIG_TOKENS = {
        "harium",
        "radium",
        "canary",
        "lithium",
        "roadrunner",
        "plutonium"
    };

    private static final String[] LITHIUM_RESOURCE_MARKERS = {
        "harium.mixins.json",
        "radium.mixins.json",
        "canary.mixins.json",
        "lithium.mixins.json",
        "roadrunner.mixins.json",
        "plutonium.mixins.json",
        "me/jellysquid/mods/lithium/common/config/LithiumConfig.class",
        "net/caffeinemc/mods/lithium/common/config/LithiumConfig.class",
        "com/abdelaziz/canary/common/config/CanaryConfig.class",
        "me/jellysquid/mods/lithium/common/entity/LithiumEntityCollisions.class",
        "net/caffeinemc/mods/lithium/common/entity/LithiumEntityCollisions.class",
        "com/abdelaziz/canary/common/entity/CanaryEntityCollisions.class",
        "me/jellysquid/mods/lithium/common/hopper/LithiumStackList.class",
        "net/caffeinemc/mods/lithium/common/hopper/LithiumStackList.class",
        "com/abdelaziz/canary/common/hopper/CanaryStackList.class",
        "me/jellysquid/mods/lithium/mixin/block/hopper/HopperBlockEntityMixin.class",
        "net/caffeinemc/mods/lithium/mixin/block/hopper/HopperBlockEntityMixin.class",
        "com/abdelaziz/canary/mixin/block/hopper/HopperBlockEntityMixin.class",
        "me/jellysquid/mods/lithium/mixin/entity/collisions/movement/EntityMixin.class",
        "net/caffeinemc/mods/lithium/mixin/entity/collisions/movement/EntityMixin.class",
        "com/abdelaziz/canary/mixin/entity/collisions/movement/EntityMixin.class",
        "me/jellysquid/mods/lithium/mixin/world/block_entity_ticking/sleeping/WrappedBlockEntityTickInvokerAccessor.class",
        "net/caffeinemc/mods/lithium/mixin/world/block_entity_ticking/sleeping/WrappedBlockEntityTickInvokerAccessor.class"
    };

    private static final Set<String> LITHIUM_YIELD_ALWAYS = Set.of(
        "LevelChunkTickerGateMixin",
        "FurnaceStackChangeMixin",
        "SignEditorChangeMixin",
        "HopperExtractHintMixin",
        "ForgeHopperExtractHintMixin",
        "LootableContainerExtractHintMixin",
        "GateBehaviorMixin",
        "ShufflingListAccessor",
        "SecondaryPoiSensorMixin",
        "CubePointRangeMixin",
        "BrainMixin",
        "PoiSectionAccessor",
        "SectionStorageMixin",
        "PoiManagerMixin",
        "BlockStatePathTypeMixin",
        "SimpleBitStorageMixin",
        "ZeroBitStorageMixin",
        "LevelChunkGetBlockMixin",
        "VoxelShapeMixin",
        "ShapesFastMixin",
        "BlockCollisionsMixin",
        "FluidStateMixin",
        "EntityTickListMixin",
        "HeightmapFastMixin",
        "ClassInstanceMultiMapFastMixin"
    );

    private static final Set<String> MOONRISE_YIELD_ALWAYS = Set.of(
        "LevelEntityQueryMixin",
        "SimpleBitStorageMixin",
        "ZeroBitStorageMixin",
        "LevelChunkGetBlockMixin",
        "VoxelShapeMixin",
        "ShapesFastMixin",
        "BlockCollisionsMixin",
        "FluidStateMixin",
        "EntityTickListMixin",
        "ChunkSkyLightSourcesMixin",
        "HeightmapFastMixin",
        "EntitySectionGridMixin",
        "EntityBoundsSyncMixin",
        "PalettedContainerFastMixin",
        "ClassInstanceMultiMapFastMixin"
    );

    private static final Set<String> STATE_HOLDER_MOD_IDS = Set.of(
        "ferritecore",
        "modernfix"
    );

    private static final Set<String> MODERNFIX_MOD_IDS = Set.of(
        "modernfix"
    );

    private static final Set<String> LIGHT_ENGINE_MOD_IDS = Set.of(
        "scalablelux",
        "starlight"
    );

    private static final Set<String> SUBLEVEL_PHYSICS_MOD_IDS = Set.of(
        "sable",
        "valkyrienskies",
        "aeronautics"
    );

    private static final Set<String> ITEM_MERGE_MOD_IDS = Set.of(
        "getittogetherdrops"
    );

    private static final Set<String> GA2_MOD_IDS = Set.of(
        "generatoraccelerator2"
    );

    private static final Set<String> CRAMMING_MOD_IDS = Set.of(
        "acceleratedrecoiling"
    );

    private static final Set<String> ASYNC_ENTITY_MOD_IDS = Set.of(
        "async",
        "async_ported",
        "asyncported",
        "async_forge",
        "asyncforge",
        "async_neoforge",
        "asyncneoforge",
        "async_fabric",
        "asyncfabric",
        "async_reborn",
        "asyncreborn",
        "asynced",
        "async_entities",
        "asyncentity",
        "async_unofficial",
        "asyncplus",
        "pasync",
        "fasync",
        "harientity",
        "harimt",
        "harimultithread",
        "hari_entity",
        "hari_mt",
        "mcmt",
        "jmt_mcmt",
        "skein",
        "paralleltick",
        "tickthreads",
        "coroutinemc",
        "tessellate"
    );

    private static final Set<String> EAGER_YIELD_ENTITY_QUERY_MOD_IDS = Set.of(
        "async",
        "async_ported",
        "asyncported",
        "async_forge",
        "asyncforge",
        "async_neoforge",
        "asyncneoforge",
        "async_fabric",
        "asyncfabric",
        "async_reborn",
        "asyncreborn",
        "asynced",
        "async_entities",
        "asyncentity",
        "async_unofficial",
        "asyncplus",
        "pasync",
        "fasync",
        "harientity",
        "harimt",
        "harimultithread",
        "hari_entity",
        "hari_mt",
        "mcmt",
        "jmt_mcmt"
    );

    private static final String[] ASYNC_RESOURCE_MARKERS = {
        "com/axalotl/async/common/ParallelProcessor.class",
        "com/axalotl/async/ParallelProcessor.class",
        "async.mixins.json",
        "async-common.mixins.json",
        "async-forge.mixins.json",
        "async-neoforge.mixins.json",
        "async-fabric.mixins.json",
        "harientity.mixins.json",
        "harimt.mixins.json",
        "harimultithread.mixins.json"
    };

    private static final Set<String> MOONRISE_MOD_IDS = Set.of(
        "moonrise"
    );

    private static final Set<String> SECTIONFLOW_MOD_IDS = Set.of(
        "sectionflow"
    );

    private static final Set<String> EXPLOSION_MOD_IDS = Set.of(
        "optitnt"
    );

    private static final String[] LITHIUM_MIXIN_JSONS = {
        "lithium.mixins.json",
        "lithium-neoforge.mixins.json",
        "lithium-fabric.mixins.json",
        "lithium-forge.mixins.json",
        "harium.mixins.json",
        "radium.mixins.json",
        "canary.mixins.json",
        "roadrunner.mixins.json",
        "plutonium.mixins.json",
        "barium.mixins.json",
        "cesium.mixins.json"
    };

    private static final Set<String> LITHIUM_EXPLOSION_RAYCAST_PRE1214 = Set.of(
        "ExplosionRaycastMixin"
    );

    private static final Set<String> LITHIUM_EXPLOSION_EXPOSURE_PRE1214 = Set.of(
        "ExplosionDamageCalcMixin",
        "ExplosionSeenDedupeMixin"
    );

    private static volatile boolean initialized;
    private static volatile boolean lithiumCompatActive;
    private static volatile boolean lithiumHasExplosionRaycast;
    private static volatile boolean lithiumHasExplosionExposure;
    private static volatile String detectedPort = "none";
    private static volatile String detectedSublevelPhysics;
    private static volatile String detectedItemMerge;
    private static volatile String detectedGa2;
    private static volatile String detectedCramming;
    private static volatile String detectedAsyncEntity;
    private static volatile String detectedEagerYieldEntityQuery;
    private static volatile String detectedMoonrise;
    private static volatile String detectedSectionFlow;
    private static volatile String detectedExplosionMod;
    private static volatile String detectedLightMod;
    private static volatile String detectedStateHolderMod;
    private static volatile String detectedModernFix;
    private static volatile boolean asyncEntityActiveFast;
    private static volatile boolean eagerYieldEntityQueryFast;
    private static volatile NetworkOptions network;
    private static volatile NetworkOptions.Yields networkYields = NetworkOptions.Yields.NONE;
    private static final Set<String> SKIPPED_MIXINS = Collections.synchronizedSet(new LinkedHashSet<>());

    @Override
    public void onLoad(String mixinPackage) {
        ensureDetected();
        if (lithiumCompatActive) {
            LOGGER.debug(
                "Nephritis detected Lithium-family optimization mod ({}). Enabling universal compatibility mode: "
                    + "yielding overlapping hopper/sleeping-BE mixins while keeping Cramming, JPS Pathfinding, "
                    + "EntityQuery, and ColliderSkip active.",
                detectedPort
            );
        }
        if (detectedSublevelPhysics != null) {
            LOGGER.debug("Nephritis detected sub-level physics mod ({}): yielding fluid, cube collision, and entity tracking mixins.", detectedSublevelPhysics);
        }
        if (detectedGa2 != null) {
            LOGGER.debug("Nephritis detected Generator Accelerator 2 ({}): yielding LevelChunkSectionFluidMixin (FluidCheckSkip will use maybeHas).", detectedGa2);
        }
        if (detectedItemMerge != null) {
            LOGGER.debug("Nephritis detected item-merge mod ({}): yielding ItemEntityMergeMixin.", detectedItemMerge);
        }
        if (detectedMoonrise != null) {
            LOGGER.debug("Nephritis detected Moonrise ({}): yielding LevelEntityQueryMixin.", detectedMoonrise);
        }
        if (detectedSectionFlow != null) {
            LOGGER.debug("Nephritis detected SectionFlow ({}): yielding cube collision mixin.", detectedSectionFlow);
        }
        if (detectedExplosionMod != null) {
            LOGGER.debug("Nephritis detected standalone explosion mod ({}): yielding explosion optimization mixins.", detectedExplosionMod);
        }
        if (detectedAsyncEntity != null) {
            if (detectedEagerYieldEntityQuery != null) {
                LOGGER.debug("Nephritis detected multithreaded entity-tick mod ({}): enabling pre-tick cramming, thread-safe JPS, and yielding AABB entity index.", detectedAsyncEntity);
            } else {
                LOGGER.debug("Nephritis detected multithreaded entity-tick mod ({}): enabling pre-tick cramming, thread-safe JPS, and off-thread AABB index guard.", detectedAsyncEntity);
            }
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simpleName = simpleName(mixinClassName);
        if (mixinClassName.contains(".mixin.explosion.")) {
            ensureDetected();
            if (detectedExplosionMod != null) {
                SKIPPED_MIXINS.add("explosion." + simpleName);
                return false;
            }
            if (detectedSublevelPhysics != null) {
                SKIPPED_MIXINS.add("explosion." + simpleName);
                return false;
            }
            //? if <1.21.4 {
            if (detectedMoonrise != null && ("ExplosionLithiumBridgeMixin".equals(simpleName)
                || LITHIUM_EXPLOSION_RAYCAST_PRE1214.contains(simpleName)
                || LITHIUM_EXPLOSION_EXPOSURE_PRE1214.contains(simpleName))) {
                SKIPPED_MIXINS.add("explosion." + simpleName);
                LOGGER.debug("Moonrise compat ({}): yielding explosion.{} (keeping fast getSeenPercent active)", detectedMoonrise, simpleName);
                return false;
            }
            if ("ExplosionLithiumBridgeMixin".equals(simpleName)) {
                return lithiumCompatActive && lithiumHasExplosionRaycast;
            }
            if (lithiumCompatActive && lithiumHasExplosionRaycast && LITHIUM_EXPLOSION_RAYCAST_PRE1214.contains(simpleName)) {
                SKIPPED_MIXINS.add("explosion." + simpleName);
                LOGGER.debug("Lithium compat ({}): yielding explosion.{} (bridging OptiTNT RayEngine via ExplosionLithiumBridge)", detectedPort, simpleName);
                return false;
            }
            if (lithiumCompatActive && lithiumHasExplosionExposure && LITHIUM_EXPLOSION_EXPOSURE_PRE1214.contains(simpleName)) {
                SKIPPED_MIXINS.add("explosion." + simpleName);
                LOGGER.debug("Lithium compat ({}): yielding explosion.{} (Lithium cache_exposure active)", detectedPort, simpleName);
                return false;
            }
            //? }
            return true;
        }
        if (mixinClassName.contains(".mixin.network.")) {
            NetworkOptions settings = network();
            boolean apply = switch (simpleName) {
                case "IntegerMixin", "LongMixin" -> settings.serialization();
                case "LongArrayMixin" -> settings.packedLongs();
                case "TrackingMixin" -> settings.tracking();
                case "ChunkMapMixin" -> settings.bitsetTracking();
                //? if >=1.21 {
                /*case "PlayerChunkSenderMixin" -> settings.bitsetTracking();
                *///? }
                case "CompressionMixin" -> settings.compression();
                case "CryptMixin", "CipherMixin" -> settings.encryption();
                case "ConnectionMixin" -> settings.flush() || settings.codec() != 0 || settings.chunkCache()
                    || settings.particleBackpressure() || settings.networkThreads() != 0;
                case "ServerTickMixin", "ServerTickEndMixin" -> settings.tickFlush() || settings.phaseFlush();
                case "BufferedSendMixin" -> settings.deferWakeups();
                case "FlushScopeMixin" -> settings.deferWakeups() || settings.phaseFlush() || settings.coalesceBlockUpdates();
                case "ParticleFilterMixin" -> settings.particleFilter() || settings.particleBackpressure();
                case "BlockCoalesceMixin", "SectionBlocksAccess" -> settings.coalesceBlockUpdates();
                case "MobVelocityMixin" -> settings.thinMobVelocity();
                case "MobPushMixin" -> settings.pacePushedMobs();
                case "EventLoopMixin", "EventLoopHolderAccess" -> settings.networkThreads() != 0;
                case "ListenerAccess" -> settings.codec() != 0 || settings.particleBackpressure();
                default -> false;
            };
            if (!apply && isNetworkMixinYielded(simpleName)) {
                SKIPPED_MIXINS.add("network." + simpleName);
            }
            return apply;
        }
        //? if !forge {
        /*if ("ForgeHopperExtractHintMixin".equals(simpleName)) {
            return false;
        }
        *///? }
        //? if <1.21.1 {
        if ("BlockStatePathTypeMixin".equals(simpleName)) {
            return false;
        }
        //? }
        //? if >=26.1 {
        /*if ("LevelChunkSectionFluidMixin".equals(simpleName) || "EntityFluidSkipMixin".equals(simpleName)) {
            return false;
        }
        *///? }
        ensureDetected();
        if (detectedSublevelPhysics != null
            && ("EntityFluidSkipMixin".equals(simpleName) || "LevelChunkSectionFluidMixin".equals(simpleName)
                || "EntityCubeCollisionMixin".equals(simpleName) || "BlockCollisionsMixin".equals(simpleName)
                || "EntityInsideAndStreamFastMixin".equals(simpleName) || "LivingEntityClimbableMixin".equals(simpleName)
                || "ItemEntityRestingMixin".equals(simpleName) || "ArrowStuckCacheMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Sub-level physics compat ({}): yielding mixin {}", detectedSublevelPhysics, simpleName);
            return false;
        }
        if (detectedSectionFlow != null && "EntityCubeCollisionMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("SectionFlow compat ({}): yielding mixin {}", detectedSectionFlow, simpleName);
            return false;
        }
        if (detectedGa2 != null && ("LevelChunkSectionFluidMixin".equals(simpleName) || "LevelChunkSectionMetaMixin".equals(simpleName)
            || "EntityInsideAndStreamFastMixin".equals(simpleName) || "LivingEntityClimbableMixin".equals(simpleName)
            || "ItemEntityRestingMixin".equals(simpleName) || "ArrowStuckCacheMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("GA2 compat ({}): yielding mixin {}", detectedGa2, simpleName);
            return false;
        }
        if (detectedStateHolderMod != null && ("StateHolderFastMixin".equals(simpleName) || "PropertyIdMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("StateHolder compat ({}): yielding mixin {}", detectedStateHolderMod, simpleName);
            return false;
        }
        if (detectedModernFix != null && "PalettedContainerFastMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("ModernFix compat ({}): yielding mixin {}", detectedModernFix, simpleName);
            return false;
        }
        if (detectedLightMod != null && "ChunkSkyLightSourcesMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Light-engine compat ({}): yielding mixin {}", detectedLightMod, simpleName);
            return false;
        }
        if (detectedItemMerge != null && "ItemEntityMergeMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Item-merge compat ({}): yielding mixin {}", detectedItemMerge, simpleName);
            return false;
        }
        if (detectedMoonrise != null && MOONRISE_YIELD_ALWAYS.contains(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Moonrise compat ({}): yielding mixin {}", detectedMoonrise, simpleName);
            return false;
        }
        if (detectedAsyncEntity != null && ("EntityTickListMixin".equals(simpleName)
            || "EntitySectionGridMixin".equals(simpleName) || "EntityBoundsSyncMixin".equals(simpleName)
            || "AttributeMapFastMixin".equals(simpleName) || "ClassInstanceMultiMapFastMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Async-entity compat ({}): yielding mixin {}", detectedAsyncEntity, simpleName);
            return false;
        }
        if (detectedEagerYieldEntityQuery != null
            && ("LevelEntityQueryMixin".equals(simpleName) || "EntitySpatialIndexMovementMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Async-entity compat ({}): yielding mixin {}", detectedEagerYieldEntityQuery, simpleName);
            return false;
        }
        if (lithiumCompatActive && LITHIUM_YIELD_ALWAYS.contains(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.debug("Lithium compat ({}): yielding mixin {}", detectedPort, simpleName);
            return false;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        String simple = simpleName(mixinClassName);
        if ("EntityForeignProbeMixin".equals(simple)) {
            ForeignMixinGuard.checkCubeCollision(targetClass);
            ForeignMixinGuard.checkFluidSkip(targetClass);
        }
        if ("LivingEntityMixin".equals(simple)) {
            ForeignMixinGuard.checkPushEntities(targetClass);
        }
        //? if <1.21.4 {
        if ("ExplosionLithiumBridgeMixin".equals(simple)) {
            wireLithiumExplosionBridge(targetClass);
        }
        //? }
    }

    //? if <1.21.4 {
    private static void wireLithiumExplosionBridge(ClassNode targetClass) {
        final String suffix = ";DDDLit/unimi/dsi/fastutil/longs/LongOpenHashSet;)V";
        MethodNode lithiumRayCast = null;
        for (MethodNode mn : targetClass.methods) {
            if ((mn.access & Opcodes.ACC_STATIC) == 0
                && mn.desc != null
                && mn.desc.startsWith("(L")
                && mn.desc.endsWith(suffix)
                && mn.name.contains("performRayCast")) {
                lithiumRayCast = mn;
                break;
            }
        }
        if (lithiumRayCast == null) {
            List<String> candidates = new ArrayList<>();
            for (MethodNode mn : targetClass.methods) {
                if (mn.desc != null && (mn.desc.contains("LongOpenHashSet") || mn.name.toLowerCase(Locale.ROOT).contains("ray")
                    || mn.name.toLowerCase(Locale.ROOT).contains("collect"))) {
                    candidates.add(mn.name + mn.desc);
                }
            }
            LOGGER.debug("ExplosionLithiumBridge: Lithium performRayCast not found on {} (candidates={}; skipping bridge)",
                targetClass.name, candidates);
            return;
        }

        final String bridgeDesc = "(L" + targetClass.name + ";" + lithiumRayCast.desc.substring(1);
        final String origCopyName = "nephritis$lithiumOrigPerformRayCast";
        MethodNode origCopy = new MethodNode(
            Opcodes.ACC_PRIVATE,
            origCopyName,
            lithiumRayCast.desc,
            lithiumRayCast.signature,
            lithiumRayCast.exceptions == null ? null : lithiumRayCast.exceptions.toArray(new String[0])
        );
        origCopy.instructions = lithiumRayCast.instructions;
        origCopy.tryCatchBlocks = lithiumRayCast.tryCatchBlocks;
        origCopy.localVariables = lithiumRayCast.localVariables;
        origCopy.maxStack = lithiumRayCast.maxStack;
        origCopy.maxLocals = lithiumRayCast.maxLocals;
        targetClass.methods.add(origCopy);

        InsnList replacement = new InsnList();
        replacement.add(new VarInsnNode(Opcodes.ALOAD, 0));
        replacement.add(new VarInsnNode(Opcodes.ALOAD, 1));
        replacement.add(new VarInsnNode(Opcodes.DLOAD, 2));
        replacement.add(new VarInsnNode(Opcodes.DLOAD, 4));
        replacement.add(new VarInsnNode(Opcodes.DLOAD, 6));
        replacement.add(new VarInsnNode(Opcodes.ALOAD, 8));
        replacement.add(new MethodInsnNode(
            Opcodes.INVOKESTATIC,
            "me/nakoulaf4/nephritis/explosion/ExplosionLithiumBridge",
            "performRayCast",
            bridgeDesc,
            false
        ));
        replacement.add(new InsnNode(Opcodes.RETURN));

        lithiumRayCast.instructions = replacement;
        lithiumRayCast.tryCatchBlocks = new ArrayList<>();
        lithiumRayCast.localVariables = null;
        lithiumRayCast.maxStack = 9;
        lithiumRayCast.maxLocals = 9;
        ExplosionLithiumBridge.setLithiumMethodName(origCopyName);
    }
    //? }

    public static boolean isLithiumCompatActive() {
        ensureDetected();
        return lithiumCompatActive;
    }

    public static String detectedLithiumPort() {
        ensureDetected();
        return detectedPort;
    }

    public static String detectedSublevelPhysicsMod() {
        ensureDetected();
        return detectedSublevelPhysics;
    }

    public static boolean isSublevelPhysicsActive() {
        ensureDetected();
        return detectedSublevelPhysics != null;
    }

    public static String detectedItemMergeMod() {
        ensureDetected();
        return detectedItemMerge;
    }

    public static boolean isItemMergeCompatActive() {
        ensureDetected();
        return detectedItemMerge != null;
    }

    public static String detectedGa2Mod() {
        ensureDetected();
        return detectedGa2;
    }

    public static boolean isGa2CompatActive() {
        ensureDetected();
        return detectedGa2 != null;
    }

    public static String detectedCrammingMod() {
        ensureDetected();
        return detectedCramming;
    }

    public static String detectedAsyncEntityMod() {
        ensureDetected();
        return detectedAsyncEntity;
    }

    public static boolean isAsyncEntityModActive() {
        if (initialized) return asyncEntityActiveFast;
        ensureDetected();
        return asyncEntityActiveFast;
    }

    public static boolean shouldYieldEntityQuery() {
        if (initialized) return eagerYieldEntityQueryFast;
        ensureDetected();
        return eagerYieldEntityQueryFast;
    }

    public static String detectedMoonriseMod() {
        ensureDetected();
        return detectedMoonrise;
    }

    public static boolean isMoonriseCompatActive() {
        ensureDetected();
        return detectedMoonrise != null;
    }

    public static String detectedMovementConflictMod() {
        ensureDetected();
        return detectedSublevelPhysics != null ? detectedSublevelPhysics : detectedSectionFlow;
    }

    public static String compatSummary() {
        ensureDetected();
        List<String> notes = new ArrayList<>();
        if (lithiumCompatActive) notes.add("lithium=" + detectedPort);
        if (detectedAsyncEntity != null) notes.add("async-entity=" + detectedAsyncEntity);
        if (detectedGa2 != null) notes.add("ga2=" + detectedGa2);
        if (detectedCramming != null) notes.add("cramming-defer=" + detectedCramming);
        if (detectedItemMerge != null) notes.add("item-merge=" + detectedItemMerge);
        if (detectedSublevelPhysics != null) notes.add("sublevel-physics=" + detectedSublevelPhysics);
        if (detectedMoonrise != null) notes.add("moonrise=" + detectedMoonrise);
        if (detectedSectionFlow != null) notes.add("sectionflow=" + detectedSectionFlow);
        if (detectedExplosionMod != null) notes.add("explosion=" + detectedExplosionMod);
        String netYield = networkYields.summary();
        if (!netYield.isEmpty()) notes.add("network-yield={" + netYield + "}");
        if (notes.isEmpty()) return "none";
        return String.join(", ", notes);
    }

    public static List<String> skippedMixins() {
        synchronized (SKIPPED_MIXINS) {
            return new ArrayList<>(SKIPPED_MIXINS);
        }
    }

    public static String statusSummary() {
        ensureDetected();
        if (!lithiumCompatActive) {
            return "INACTIVE (mode=" + modeSetting() + ", detected=none)";
        }
        List<String> skipped = skippedMixins();
        return "ACTIVE (detected=" + detectedPort
            + ", yielded=" + skipped.size()
            + (skipped.isEmpty() ? "" : " [" + String.join(", ", skipped) + "]")
            + "; Cramming/JPS/EntityQuery/ColliderSkip ACTIVE)";
    }

    private static String modeSetting() {
        String sys = System.getProperty(COMPAT_PROPERTY);
        if (sys != null && !sys.isBlank()) {
            return sys.trim().toLowerCase(Locale.ROOT);
        }
        String fromToml = readTomlLithiumCompat();
        return fromToml != null ? fromToml : "auto";
    }

    public static NetworkOptions network() {
        ensureDetected();
        return network;
    }

    private static Path configDirectory() {
        //? if forge {
        return net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get();
        //? } else if neoforge {
        /*return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
        *///? } else {
        /*return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
        *///? }
    }

    private static String readTomlLithiumCompat() {
        try {
            Path configDir = configDirectory();
            if (configDir == null) return null;
            Path file = configDir.resolve("nephritis-common.toml");
            if (!Files.isRegularFile(file)) return null;
            for (String line : Files.readAllLines(file, java.nio.charset.StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#") || !trimmed.startsWith("lithiumCompat")) continue;
                int eq = trimmed.indexOf('=');
                if (eq < 0) continue;
                String val = trimmed.substring(eq + 1).trim();
                int comment = val.indexOf('#');
                if (comment >= 0) val = val.substring(0, comment).trim();
                if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
                    val = val.substring(1, val.length() - 1).trim();
                }
                String lower = val.toLowerCase(Locale.ROOT);
                if ("auto".equals(lower) || "force".equals(lower) || "off".equals(lower)
                    || "true".equals(lower) || "false".equals(lower)) {
                    return lower;
                }
            }
        } catch (Throwable ignored) {

        }
        return null;
    }

    private static void ensureDetected() {
        if (initialized) return;
        synchronized (NephritisMixinPlugin.class) {
            if (initialized) return;
            String mode = modeSetting();
            if ("off".equals(mode) || "false".equals(mode) || "disable".equals(mode) || "disabled".equals(mode)) {
                lithiumCompatActive = false;
                detectedPort = "disabled";
            } else if ("force".equals(mode) || "true".equals(mode) || "on".equals(mode) || "enable".equals(mode) || "enabled".equals(mode)) {
                lithiumCompatActive = true;
                detectedPort = "forced:-D" + COMPAT_PROPERTY + "=" + mode;
            } else {
                String found = detectLithiumPort();
                if (found != null) {
                    lithiumCompatActive = true;
                    detectedPort = found;
                } else {
                    lithiumCompatActive = false;
                    detectedPort = "none";
                }
            }
            //? if <1.21.4 {
            if (lithiumCompatActive) {
                detectLithiumExplosionHooks();
            }
            //? }
            detectedSublevelPhysics = detectAnyMod(SUBLEVEL_PHYSICS_MOD_IDS);
            detectedItemMerge = detectAnyMod(ITEM_MERGE_MOD_IDS);
            detectedGa2 = detectAnyMod(GA2_MOD_IDS);
            detectedCramming = detectAnyMod(CRAMMING_MOD_IDS);
            detectedEagerYieldEntityQuery = detectAnyMod(EAGER_YIELD_ENTITY_QUERY_MOD_IDS);
            if (detectedEagerYieldEntityQuery == null) {
                detectedEagerYieldEntityQuery = detectAsyncForkResource();
            }
            detectedAsyncEntity = detectedEagerYieldEntityQuery != null
                ? detectedEagerYieldEntityQuery
                : detectAnyMod(ASYNC_ENTITY_MOD_IDS);
            detectedMoonrise = detectAnyMod(MOONRISE_MOD_IDS);
            detectedSectionFlow = detectAnyMod(SECTIONFLOW_MOD_IDS);
            detectedExplosionMod = detectAnyMod(EXPLOSION_MOD_IDS);
            detectedLightMod = detectAnyMod(LIGHT_ENGINE_MOD_IDS);
            detectedStateHolderMod = detectAnyMod(STATE_HOLDER_MOD_IDS);
            detectedModernFix = detectAnyMod(MODERNFIX_MOD_IDS);
            asyncEntityActiveFast = detectedAsyncEntity != null;
            eagerYieldEntityQueryFast = detectedEagerYieldEntityQuery != null;
            String yieldCodecs = detectAnyMod(Set.of(
                "krypton", "krypton_fnp", "krypton_hybrid", "kryptonhybrid", "krypton_reprocessing",
                "velonet", "kryptonplus", "neb", "nebw", "notenoughbandwidth", "networkop",
                "zstd_compresser", "zstdcompresser", "sendpacketsrust",
                "viafabric", "viafabricplus", "viaforge"
            ));
            String yieldVarInt = detectAnyMod(Set.of(
                "krypton", "krypton_fnp", "krypton_hybrid", "kryptonhybrid",
                "krypton_reprocessing", "velonet", "kryptonplus"
            ));
            String yieldFlush = detectAnyMod(Set.of(
                "krypton_hybrid", "kryptonhybrid", "velonet", "pulsenet"
            ));
            String yieldLazySubmit = detectAnyMod(Set.of("vmp"));
            String yieldEventLoop = detectAnyMod(Set.of("vmp", "pulsenet"));
            String yieldParticles = detectAnyMod(Set.of("pulsenet"));
            String yieldMobTraffic = detectAnyMod(Set.of("pulsenet"));
            String yieldTracker = detectedMoonrise != null ? detectedMoonrise
                : detectedAsyncEntity != null ? detectedAsyncEntity
                : detectedSublevelPhysics != null ? detectedSublevelPhysics
                : detectAnyMod(Set.of("vmp", "c2me-opts-entity-tracking"));
            networkYields = new NetworkOptions.Yields(
                yieldCodecs, yieldVarInt, yieldFlush, yieldLazySubmit,
                yieldTracker, yieldEventLoop, yieldParticles, yieldMobTraffic, null
            );
            network = NetworkOptions.read(configDirectory(), networkYields);
            LOGGER.debug("Nephritis network configuration {}", network);
            initialized = true;
        }
    }

    private static String detectLithiumPort() {
        String byModList = detectViaLoaderModList();
        if (byModList != null) {
            return byModList;
        }
        return detectViaClasspathResources();
    }

    //? if forge {
    private static String detectViaLoaderModList() {
        try {
            net.minecraftforge.fml.loading.LoadingModList modList = net.minecraftforge.fml.loading.LoadingModList.get();
            if (modList == null) return null;

            for (String id : KNOWN_LITHIUM_MOD_IDS) {
                if (modList.getModFileById(id) != null) {
                    return "mod:" + id;
                }
            }

            List<net.minecraftforge.fml.loading.moddiscovery.ModFileInfo> modFiles = modList.getModFiles();
            if (modFiles == null) return null;

            for (net.minecraftforge.fml.loading.moddiscovery.ModFileInfo fileInfo : modFiles) {
                if (fileInfo == null) continue;
                String label = firstModId(fileInfo);

                for (net.minecraftforge.forgespi.language.IModInfo modInfo : fileInfo.getMods()) {
                    if (modInfo == null || modInfo.getModId() == null) continue;
                    String idLower = modInfo.getModId().toLowerCase(Locale.ROOT);
                    if (KNOWN_LITHIUM_MOD_IDS.contains(idLower)) {
                        return "mod:" + idLower;
                    }
                }

                net.minecraftforge.forgespi.locating.IModFile modFile = fileInfo.getFile();
                if (modFile == null) continue;

                Object mixinConfigs = fileInfo.getFileProperties().get("MixinConfigs");
                if (mixinConfigs != null) {
                    String configsLower = mixinConfigs.toString().toLowerCase(Locale.ROOT);
                    for (String token : LITHIUM_MIXIN_CONFIG_TOKENS) {
                        if (configsLower.contains(token + ".mixins.json")
                            || configsLower.contains(token + "-mixins.json")
                            || configsLower.contains(token + ".mixin.json")) {
                            return "mixin-config:" + label + "(" + token + ")";
                        }
                    }
                }

                for (String marker : LITHIUM_RESOURCE_MARKERS) {
                    try {
                        Path resource = modFile.findResource(marker.split("/"));
                        if (resource != null && Files.exists(resource)) {
                            return "resource:" + label + "(" + marker + ")";
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String firstModId(net.minecraftforge.fml.loading.moddiscovery.ModFileInfo fileInfo) {
        try {
            List<net.minecraftforge.forgespi.language.IModInfo> mods = fileInfo.getMods();
            if (mods != null && !mods.isEmpty() && mods.get(0) != null && mods.get(0).getModId() != null) {
                return mods.get(0).getModId();
            }
            if (fileInfo.getFile() != null && fileInfo.getFile().getFileName() != null) {
                return fileInfo.getFile().getFileName();
            }
        } catch (Throwable ignored) {
        }
        return "unknown";
    }
    private static String detectAnyMod(Set<String> ids) {
        try {
            net.minecraftforge.fml.loading.LoadingModList modList = net.minecraftforge.fml.loading.LoadingModList.get();
            if (modList == null) return null;
            for (String id : ids) {
                if (modList.getModFileById(id) != null) return id;
            }
            List<net.minecraftforge.fml.loading.moddiscovery.ModFileInfo> modFiles = modList.getModFiles();
            if (modFiles == null) return null;
            for (net.minecraftforge.fml.loading.moddiscovery.ModFileInfo fileInfo : modFiles) {
                if (fileInfo == null) continue;
                for (net.minecraftforge.forgespi.language.IModInfo modInfo : fileInfo.getMods()) {
                    if (modInfo == null || modInfo.getModId() == null) continue;
                    String idLower = modInfo.getModId().toLowerCase(Locale.ROOT);
                    if (ids.contains(idLower)) return idLower;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    //? } else if neoforge {
    /*private static String detectAnyMod(Set<String> ids) {
        try {
            net.neoforged.fml.loading.LoadingModList modList = net.neoforged.fml.loading.LoadingModList.get();
            if (modList == null) return null;
            for (String id : ids) {
                if (modList.getModFileById(id) != null) return id;
            }
            for (var fileInfo : modList.getModFiles()) {
                if (fileInfo == null) continue;
                for (var modInfo : fileInfo.getMods()) {
                    if (modInfo == null || modInfo.getModId() == null) continue;
                    String idLower = modInfo.getModId().toLowerCase(Locale.ROOT);
                    if (ids.contains(idLower)) return idLower;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String detectViaLoaderModList() {
        try {
            net.neoforged.fml.loading.LoadingModList modList = net.neoforged.fml.loading.LoadingModList.get();
            if (modList == null) return null;

            for (String id : KNOWN_LITHIUM_MOD_IDS) {
                if (modList.getModFileById(id) != null) {
                    return "mod:" + id;
                }
            }

            for (var fileInfo : modList.getModFiles()) {
                if (fileInfo == null) continue;
                for (var modInfo : fileInfo.getMods()) {
                    if (modInfo == null || modInfo.getModId() == null) continue;
                    String idLower = modInfo.getModId().toLowerCase(Locale.ROOT);
                    if (KNOWN_LITHIUM_MOD_IDS.contains(idLower)) {
                        return "mod:" + idLower;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    *///? } else {
    /*private static String detectAnyMod(Set<String> ids) {
        try {
            net.fabricmc.loader.api.FabricLoader loader = net.fabricmc.loader.api.FabricLoader.getInstance();
            if (loader == null) return null;
            for (String id : ids) {
                if (loader.isModLoaded(id)) return id;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String detectViaLoaderModList() {
        try {
            net.fabricmc.loader.api.FabricLoader loader = net.fabricmc.loader.api.FabricLoader.getInstance();
            if (loader == null) return null;
            for (String id : KNOWN_LITHIUM_MOD_IDS) {
                if (loader.isModLoaded(id)) {
                    return "mod:" + id;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    *///? }

    private static void detectLithiumExplosionHooks() {
        boolean foundAnyJson = false;
        boolean hasRaycast = false;
        boolean hasExposure = false;
        for (String jsonPath : LITHIUM_MIXIN_JSONS) {
            String content = readClasspathResourceText(jsonPath);
            if (content == null) continue;
            foundAnyJson = true;
            if (content.contains("world.explosions.ExplosionMixin")
                || content.contains("world.explosions.block_raycast.ExplosionMixin")) {
                hasRaycast = true;
            }
            if (content.contains("world.explosions.cache_exposure.ExplosionMixin")) {
                hasExposure = true;
            }
        }
        if (!foundAnyJson) {
            lithiumHasExplosionRaycast = true;
            lithiumHasExplosionExposure = true;
            LOGGER.debug("Lithium explosion inspection: mixin JSON unreadable; defaulting to bridge mode");
        } else {
            lithiumHasExplosionRaycast = hasRaycast;
            lithiumHasExplosionExposure = hasExposure;
            LOGGER.debug("Lithium explosion inspection: raycastMixin={}, cacheExposureMixin={} ({})",
                hasRaycast, hasExposure,
                hasRaycast ? "bridging OptiTNT RayEngine" : "full OptiTNT Explosion mixins active directly");
        }
    }

    private static String readClasspathResourceText(String resourcePath) {
        try (InputStream in = MixinService.getService().getResourceAsStream(resourcePath)) {
            if (in != null) return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException | LinkageError ignored) {
        }
        ClassLoader ownLoader = NephritisMixinPlugin.class.getClassLoader();
        if (ownLoader != null) {
            try (InputStream in = ownLoader.getResourceAsStream(resourcePath)) {
                if (in != null) return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException ignored) {
            }
        }
        ClassLoader ctxLoader = Thread.currentThread().getContextClassLoader();
        if (ctxLoader != null && ctxLoader != ownLoader) {
            try (InputStream in = ctxLoader.getResourceAsStream(resourcePath)) {
                if (in != null) return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return readLithiumModResourceText(resourcePath);
    }

    //? if forge {
    private static String readLithiumModResourceText(String resourcePath) {
        try {
            net.minecraftforge.fml.loading.LoadingModList modList = net.minecraftforge.fml.loading.LoadingModList.get();
            if (modList == null) return null;
            String[] parts = resourcePath.split("/");
            for (String id : KNOWN_LITHIUM_MOD_IDS) {
                var fileInfo = modList.getModFileById(id);
                if (fileInfo == null || fileInfo.getFile() == null) continue;
                Path p = fileInfo.getFile().findResource(parts);
                if (p != null && Files.exists(p)) return Files.readString(p);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    //? } else if neoforge && <1.21.4 {
    /*private static String readLithiumModResourceText(String resourcePath) {
        try {
            net.neoforged.fml.loading.LoadingModList modList = net.neoforged.fml.loading.LoadingModList.get();
            if (modList == null) return null;
            String[] parts = resourcePath.split("/");
            for (String id : KNOWN_LITHIUM_MOD_IDS) {
                var fileInfo = modList.getModFileById(id);
                if (fileInfo == null || fileInfo.getFile() == null) continue;
                Path p = fileInfo.getFile().findResource(parts);
                if (p != null && Files.exists(p)) return Files.readString(p);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    *///? } else if fabric {
    /*private static String readLithiumModResourceText(String resourcePath) {
        try {
            net.fabricmc.loader.api.FabricLoader loader = net.fabricmc.loader.api.FabricLoader.getInstance();
            if (loader == null) return null;
            for (String id : KNOWN_LITHIUM_MOD_IDS) {
                var opt = loader.getModContainer(id);
                if (opt.isEmpty()) continue;
                var p = opt.get().findPath(resourcePath);
                if (p.isPresent() && Files.exists(p.get())) return Files.readString(p.get());
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    *///? } else {
    /*private static String readLithiumModResourceText(String resourcePath) {
        return null;
    }
    *///? }

    private static String detectAsyncForkResource() {
        String byClasspath = detectViaClasspathResources(ASYNC_RESOURCE_MARKERS);
        if (byClasspath != null) {
            return byClasspath;
        }
        return detectAsyncModFileMarkers();
    }

    //? if forge {
    private static String detectAsyncModFileMarkers() {
        try {
            net.minecraftforge.fml.loading.LoadingModList modList = net.minecraftforge.fml.loading.LoadingModList.get();
            if (modList == null) return null;
            List<net.minecraftforge.fml.loading.moddiscovery.ModFileInfo> modFiles = modList.getModFiles();
            if (modFiles == null) return null;
            for (net.minecraftforge.fml.loading.moddiscovery.ModFileInfo fileInfo : modFiles) {
                if (fileInfo == null || fileInfo.getFile() == null) continue;
                String label = firstModId(fileInfo);
                for (String marker : ASYNC_RESOURCE_MARKERS) {
                    try {
                        Path resource = fileInfo.getFile().findResource(marker.split("/"));
                        if (resource != null && Files.exists(resource)) {
                            return "async-resource:" + label + "(" + marker + ")";
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    //? } else if neoforge && <=1.21.8 {
    /*private static String detectAsyncModFileMarkers() {
        try {
            net.neoforged.fml.loading.LoadingModList modList = net.neoforged.fml.loading.LoadingModList.get();
            if (modList == null) return null;
            for (var fileInfo : modList.getModFiles()) {
                if (fileInfo == null || fileInfo.getFile() == null) continue;
                for (String marker : ASYNC_RESOURCE_MARKERS) {
                    try {
                        Path resource = fileInfo.getFile().findResource(marker.split("/"));
                        if (resource != null && Files.exists(resource)) {
                            String label = fileInfo.getMods().isEmpty() ? fileInfo.getFile().getFileName() : fileInfo.getMods().get(0).getModId();
                            return "async-resource:" + label + "(" + marker + ")";
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    *///? } else if fabric {
    /*private static String detectAsyncModFileMarkers() {
        try {
            net.fabricmc.loader.api.FabricLoader loader = net.fabricmc.loader.api.FabricLoader.getInstance();
            if (loader == null) return null;
            for (var container : loader.getAllMods()) {
                String id = container.getMetadata().getId();
                for (String marker : ASYNC_RESOURCE_MARKERS) {
                    var p = container.findPath(marker);
                    if (p.isPresent() && Files.exists(p.get())) {
                        return "async-resource:" + id + "(" + marker + ")";
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    *///? } else {
    /*private static String detectAsyncModFileMarkers() {
        return null;
    }
    *///? }

    private static String detectViaClasspathResources() {
        return detectViaClasspathResources(LITHIUM_RESOURCE_MARKERS);
    }

    private static String detectViaClasspathResources(String[] markers) {
        ClassLoader ownLoader = NephritisMixinPlugin.class.getClassLoader();
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        for (String marker : markers) {
            if (hasMixinServiceResource(marker)) {
                return "service-resource:" + marker;
            }
            if (ownLoader != null && ownLoader.getResource(marker) != null) {
                return "classpath:" + marker;
            }
            if (contextLoader != null && contextLoader != ownLoader && contextLoader.getResource(marker) != null) {
                return "context-classpath:" + marker;
            }
        }
        return null;
    }

    private static boolean hasMixinServiceResource(String resourcePath) {
        try (InputStream in = MixinService.getService().getResourceAsStream(resourcePath)) {
            return in != null;
        } catch (IOException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean isNetworkMixinYielded(String simpleName) {
        NetworkOptions.Yields y = networkYields;
        if (y.fullConflict() != null) return true;
        return switch (simpleName) {
            case "IntegerMixin", "LongMixin" -> y.varInt() != null;
            case "TrackingMixin", "ChunkMapMixin", "PlayerChunkSenderMixin" -> y.tracker() != null;
            case "CompressionMixin", "CryptMixin", "CipherMixin" -> y.pipelineCodecs() != null;
            case "ServerTickMixin", "ServerTickEndMixin", "FlushScopeMixin" -> y.flush() != null;
            case "BufferedSendMixin" -> y.flush() != null || y.lazySubmit() != null;
            case "ParticleFilterMixin" -> y.particles() != null;
            case "MobVelocityMixin", "MobPushMixin" -> y.mobTraffic() != null;
            case "EventLoopMixin", "EventLoopHolderAccess" -> y.eventLoop() != null;
            default -> false;
        };
    }

    private static String simpleName(String fqcn) {
        int idx = fqcn.lastIndexOf('.');
        return idx >= 0 ? fqcn.substring(idx + 1) : fqcn;
    }
}
