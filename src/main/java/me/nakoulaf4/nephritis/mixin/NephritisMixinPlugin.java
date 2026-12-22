package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.network.NetworkOptions;
import org.objectweb.asm.tree.ClassNode;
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
        "LootableContainerExtractHintMixin"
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
        "skein"
    );

    private static final Set<String> EAGER_YIELD_ENTITY_QUERY_MOD_IDS = Set.of(
        "async"
    );

    private static final Set<String> MOONRISE_MOD_IDS = Set.of(
        "moonrise"
    );

    private static final Set<String> SECTIONFLOW_MOD_IDS = Set.of(
        "sectionflow"
    );

    private static volatile boolean initialized;
    private static volatile boolean lithiumCompatActive;
    private static volatile String detectedPort = "none";
    private static volatile String detectedSublevelPhysics;
    private static volatile String detectedItemMerge;
    private static volatile String detectedGa2;
    private static volatile String detectedCramming;
    private static volatile String detectedAsyncEntity;
    private static volatile String detectedEagerYieldEntityQuery;
    private static volatile String detectedMoonrise;
    private static volatile String detectedSectionFlow;
    private static volatile NetworkOptions network;
    private static volatile NetworkOptions.Yields networkYields = NetworkOptions.Yields.NONE;
    private static final Set<String> SKIPPED_MIXINS = Collections.synchronizedSet(new LinkedHashSet<>());

    @Override
    public void onLoad(String mixinPackage) {
        ensureDetected();
        if (lithiumCompatActive) {
            LOGGER.info(
                "Nephritis detected Lithium-family optimization mod ({}). Enabling universal compatibility mode: "
                    + "yielding overlapping hopper/sleeping-BE mixins while keeping Cramming, JPS Pathfinding, "
                    + "EntityQuery, and ColliderSkip active.",
                detectedPort
            );
        }
        if (detectedSublevelPhysics != null) {
            LOGGER.info("Nephritis detected sub-level physics mod ({}): yielding fluid, cube collision, and entity tracking mixins.", detectedSublevelPhysics);
        }
        if (detectedGa2 != null) {
            LOGGER.info("Nephritis detected Generator Accelerator 2 ({}): yielding LevelChunkSectionFluidMixin (FluidCheckSkip will use maybeHas).", detectedGa2);
        }
        if (detectedItemMerge != null) {
            LOGGER.info("Nephritis detected item-merge mod ({}): yielding ItemEntityMergeMixin.", detectedItemMerge);
        }
        if (detectedMoonrise != null) {
            LOGGER.info("Nephritis detected Moonrise ({}): yielding LevelEntityQueryMixin.", detectedMoonrise);
        }
        if (detectedSectionFlow != null) {
            LOGGER.info("Nephritis detected SectionFlow ({}): yielding cube collision mixin.", detectedSectionFlow);
        }
        if (detectedAsyncEntity != null) {
            if (detectedEagerYieldEntityQuery != null) {
                LOGGER.info("Nephritis detected multithreaded entity-tick mod ({}): enabling pre-tick cramming, thread-safe JPS, and yielding AABB entity index.", detectedAsyncEntity);
            } else {
                LOGGER.info("Nephritis detected multithreaded entity-tick mod ({}): enabling pre-tick cramming, thread-safe JPS, and off-thread AABB index guard.", detectedAsyncEntity);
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
        //? if >=26.1 {
        /*if ("LevelChunkSectionFluidMixin".equals(simpleName) || "EntityFluidSkipMixin".equals(simpleName)) {
            return false;
        }
        *///? }
        ensureDetected();
        if (detectedSublevelPhysics != null
            && ("EntityFluidSkipMixin".equals(simpleName) || "LevelChunkSectionFluidMixin".equals(simpleName)
                || "EntityCubeCollisionMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Sub-level physics compat ({}): yielding mixin {}", detectedSublevelPhysics, simpleName);
            return false;
        }
        if (detectedSectionFlow != null && "EntityCubeCollisionMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("SectionFlow compat ({}): yielding mixin {}", detectedSectionFlow, simpleName);
            return false;
        }
        if (detectedGa2 != null && "LevelChunkSectionFluidMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("GA2 compat ({}): yielding mixin {} (FluidCheckSkip falls back to maybeHas)", detectedGa2, simpleName);
            return false;
        }
        if (detectedItemMerge != null && "ItemEntityMergeMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Item-merge compat ({}): yielding mixin {}", detectedItemMerge, simpleName);
            return false;
        }
        if (detectedMoonrise != null && "LevelEntityQueryMixin".equals(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Moonrise compat ({}): yielding mixin {}", detectedMoonrise, simpleName);
            return false;
        }
        if (detectedEagerYieldEntityQuery != null
            && ("LevelEntityQueryMixin".equals(simpleName) || "EntitySpatialIndexMovementMixin".equals(simpleName))) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Async-entity compat ({}): yielding mixin {}", detectedEagerYieldEntityQuery, simpleName);
            return false;
        }
        if (lithiumCompatActive && LITHIUM_YIELD_ALWAYS.contains(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Lithium compat ({}): yielding mixin {}", detectedPort, simpleName);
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
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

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
        ensureDetected();
        return detectedAsyncEntity != null;
    }

    public static boolean shouldYieldEntityQuery() {
        ensureDetected();
        return detectedEagerYieldEntityQuery != null;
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
            detectedSublevelPhysics = detectAnyMod(SUBLEVEL_PHYSICS_MOD_IDS);
            detectedItemMerge = detectAnyMod(ITEM_MERGE_MOD_IDS);
            detectedGa2 = detectAnyMod(GA2_MOD_IDS);
            detectedCramming = detectAnyMod(CRAMMING_MOD_IDS);
            detectedEagerYieldEntityQuery = detectAnyMod(EAGER_YIELD_ENTITY_QUERY_MOD_IDS);
            detectedAsyncEntity = detectedEagerYieldEntityQuery != null
                ? detectedEagerYieldEntityQuery
                : detectAnyMod(ASYNC_ENTITY_MOD_IDS);
            detectedMoonrise = detectAnyMod(MOONRISE_MOD_IDS);
            detectedSectionFlow = detectAnyMod(SECTIONFLOW_MOD_IDS);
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
            LOGGER.info("Nephritis network configuration {}", network);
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

    private static String detectViaClasspathResources() {
        ClassLoader ownLoader = NephritisMixinPlugin.class.getClassLoader();
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        for (String marker : LITHIUM_RESOURCE_MARKERS) {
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
