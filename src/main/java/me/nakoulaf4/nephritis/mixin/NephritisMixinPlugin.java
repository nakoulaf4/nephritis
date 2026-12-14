package me.nakoulaf4.nephritis.mixin;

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
    private static final String REDSTONE_EXPERIMENTAL_PROPERTY = "nephritis.redstone.experimental";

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

    private static final Set<String> LITHIUM_YIELD_WHEN_REDSTONE_OFF = Set.of(
        "RedStoneWireBlockMixin",
        "RedStoneWireBlockAccessorMixin"
    );

    private static volatile boolean initialized;
    private static volatile boolean lithiumCompatActive;
    private static volatile String detectedPort = "none";
    private static final Set<String> SKIPPED_MIXINS = Collections.synchronizedSet(new LinkedHashSet<>());

    @Override
    public void onLoad(String mixinPackage) {
        ensureDetected();
        if (lithiumCompatActive) {
            LOGGER.info(
                "Nephritis detected Lithium-family optimization mod ({}). Enabling universal compatibility mode: "
                    + "yielding overlapping hopper/sleeping-BE/redstone mixins while keeping Cramming, JPS Pathfinding, "
                    + "EntityQuery, and ColliderSkip active.",
                detectedPort
            );
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simpleName = simpleName(mixinClassName);
        //? if !forge {
        /*if ("ForgeHopperExtractHintMixin".equals(simpleName)) {
            return false;
        }
        *///? }
        //? if >=1.21.4 {
        /*if ("RedStoneWireBlockMixin".equals(simpleName) || "RedStoneWireBlockAccessorMixin".equals(simpleName)) {
            return false;
        }
        *///? }
        //? if >=26.1 {
        /*if ("LevelChunkSectionFluidMixin".equals(simpleName) || "EntityFluidSkipMixin".equals(simpleName)) {
            return false;
        }
        *///? }
        ensureDetected();
        if (!lithiumCompatActive) {
            return true;
        }
        if (LITHIUM_YIELD_ALWAYS.contains(simpleName)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Lithium compat ({}): yielding mixin {}", detectedPort, simpleName);
            return false;
        }
        if (LITHIUM_YIELD_WHEN_REDSTONE_OFF.contains(simpleName)
            && !Boolean.getBoolean(REDSTONE_EXPERIMENTAL_PROPERTY)) {
            SKIPPED_MIXINS.add(simpleName);
            LOGGER.info("Lithium compat ({}): yielding mixin {} (redstone experimental is off)", detectedPort, simpleName);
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

    private static String readTomlLithiumCompat() {
        try {
            //? if forge {
            Path configDir = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get();
            //? } else if neoforge {
            /*Path configDir = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
            *///? } else {
            /*Path configDir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
            *///? }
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
    //? } else if neoforge {
    /*private static String detectViaLoaderModList() {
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
    /*private static String detectViaLoaderModList() {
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

    private static String simpleName(String fqcn) {
        int idx = fqcn.lastIndexOf('.');
        return idx >= 0 ? fqcn.substring(idx + 1) : fqcn;
    }
}
