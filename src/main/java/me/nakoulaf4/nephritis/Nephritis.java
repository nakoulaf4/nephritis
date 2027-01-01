package me.nakoulaf4.nephritis;

import com.mojang.logging.LogUtils;
import me.nakoulaf4.nephritis.client.NephritisClient;
import me.nakoulaf4.nephritis.command.NephritisCommand;
import me.nakoulaf4.nephritis.config.NephritisConfig;
import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.VillagePoiFastPath;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.monitor.MonitorManager;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import me.nakoulaf4.nephritis.network.NetworkHello;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import me.nakoulaf4.nephritis.pathfinding.PathingEvents;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Properties;

//? if forge {
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
//? } else if neoforge {
/*import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.EventPriority;
*///? } else {
/*import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
*///? }
//? if fabric && >=26.1 {
/*import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
*///? } else if fabric {
/*import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
*///? }
//? if fabric {
/*import net.fabricmc.loader.api.FabricLoader;
*///? }

//? if forge || neoforge {
@Mod(Nephritis.MOD_ID)
public final class Nephritis {
//? } else {
/*public final class Nephritis implements ModInitializer {
*///? }
    public static final String MOD_ID = "nephritis";
    public static final Logger LOGGER = LogUtils.getLogger();

    //? if forge {
    public Nephritis() {
        bootstrap(FMLPaths.CONFIGDIR.get(), "Forge");
        NetworkHello.register();
        if (FMLEnvironment.dist == Dist.CLIENT) {
            NephritisClient.register();
        }
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> NephritisCommand.register(e.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.START) {
                MonitorManager.onServerTickStart();
                if (NephritisMixinPlugin.isAsyncEntityModActive()) {
                    CrammingDispatcher.preTickServer(e.getServer());
                }
            } else {
                MonitorManager.onServerTickEnd(e.getServer());
            }
        });
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, (EntityJoinLevelEvent e) -> {
            if (!e.isCanceled() && e.getLevel() instanceof ServerLevel level) {
                EntityQueryIndex.onEntityJoin(level, e.getEntity());
                CrammingDispatcher.onEntityJoin(level, e.getEntity());
                EntitySoAManager.onEntityJoin(level, e.getEntity());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((EntityLeaveLevelEvent e) -> {
            if (e.getLevel() instanceof ServerLevel level) {
                EntityQueryIndex.onEntityLeave(level, e.getEntity());
                CrammingDispatcher.onEntityLeave(level, e.getEntity());
                EntitySoAManager.onEntityLeave(level, e.getEntity());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level) {
                EntityQueryIndex.onLevelUnload(level);
                CrammingDispatcher.onLevelUnload(level);
                EntitySoAManager.onLevelUnload(level);
                VillagePoiFastPath.onLevelUnload(level);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((ChunkEvent.Load e) -> PathingEvents.onChunkChanged(e.getLevel(), e.getChunk()));
        MinecraftForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> PathingEvents.onChunkChanged(e.getLevel(), e.getChunk()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> onServerStopping());
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> PathingEvents.onServerStopped());
    }
    //? } else if neoforge {
    /*public Nephritis(ModContainer container) {
        bootstrap(FMLPaths.CONFIGDIR.get(), "NeoForge");
        container.getEventBus().addListener(NetworkHello::register);
        if (isNeoForgeClient()) {
            NephritisClient.register(container);
        }
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> NephritisCommand.register(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre e) -> {
            MonitorManager.onServerTickStart();
            if (NephritisMixinPlugin.isAsyncEntityModActive()) {
                CrammingDispatcher.preTickServer(e.getServer());
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> MonitorManager.onServerTickEnd(e.getServer()));
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (EntityJoinLevelEvent e) -> {
            if (!e.isCanceled() && e.getLevel() instanceof ServerLevel level) {
                EntityQueryIndex.onEntityJoin(level, e.getEntity());
                CrammingDispatcher.onEntityJoin(level, e.getEntity());
                EntitySoAManager.onEntityJoin(level, e.getEntity());
            }
        });
        NeoForge.EVENT_BUS.addListener((EntityLeaveLevelEvent e) -> {
            if (e.getLevel() instanceof ServerLevel level) {
                EntityQueryIndex.onEntityLeave(level, e.getEntity());
                CrammingDispatcher.onEntityLeave(level, e.getEntity());
                EntitySoAManager.onEntityLeave(level, e.getEntity());
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level) {
                EntityQueryIndex.onLevelUnload(level);
                CrammingDispatcher.onLevelUnload(level);
                EntitySoAManager.onLevelUnload(level);
                VillagePoiFastPath.onLevelUnload(level);
            }
        });
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load e) -> PathingEvents.onChunkChanged(e.getLevel(), e.getChunk()));
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> PathingEvents.onChunkChanged(e.getLevel(), e.getChunk()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> onServerStopping());
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> PathingEvents.onServerStopped());
    }
    *///? } else {
    /*@Override
    public void onInitialize() {
        bootstrap(FabricLoader.getInstance().getConfigDir(), "Fabric");
        NetworkHello.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> NephritisCommand.register(dispatcher));
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            MonitorManager.onServerTickStart();
            if (NephritisMixinPlugin.isAsyncEntityModActive()) {
                CrammingDispatcher.preTickServer(server);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(MonitorManager::onServerTickEnd);
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            EntityQueryIndex.onEntityJoin(world, entity);
            CrammingDispatcher.onEntityJoin(world, entity);
            EntitySoAManager.onEntityJoin(world, entity);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            EntityQueryIndex.onEntityLeave(world, entity);
            CrammingDispatcher.onEntityLeave(world, entity);
            EntitySoAManager.onEntityLeave(world, entity);
        });
        registerFabricWorldAndChunkEvents();
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> onServerStopping());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PathingEvents.onServerStopped());
    }
    *///? }

    private static void bootstrap(Path configDir, String loaderName) {
        NativeBridge.initialize();
        NephritisConfig.init(configDir);
        String crammingMod = NephritisMixinPlugin.detectedCrammingMod();
        if (crammingMod != null) {
            CrammingDispatcher.deferTo(crammingMod);
        }
        EntitySoAManager.initCompat();
        String nativeInfo = CrammingDispatcher.backendStatus()
            + (NativeBridge.isAabbAvailable() ? "/" + NativeBridge.aabbKernel() : "");
        LOGGER.info("Nephritis {} ({}) loaded [preset={}, native={}, compat={}]",
            BuildInfo.VERSION, loaderName, NephritisConfig.activePreset().displayName,
            nativeInfo, NephritisMixinPlugin.compatSummary());
        LOGGER.debug("Lithium-port compat: {}", NephritisMixinPlugin.statusSummary());
        MonitorManager.logHardware();
        LOGGER.debug("Cramming optimizer: {} backend={}", CrammingDispatcher.isEnabled() ? "enabled" : "disabled", CrammingDispatcher.backendStatus());
        LOGGER.debug("Pathfinding: {}", JpsPathEngine.status());
    }

    private static void onServerStopping() {
        EntityQueryIndex.onServerStopping();
        CrammingDispatcher.onServerStopping();
        EntitySoAManager.onServerStopping();
        VillagePoiFastPath.onServerStopping();
        ExplosionOptimizer.clearCaches();
        MonitorManager.onServerStopping();
    }

    //? if neoforge && >=1.21.10 {
    /*private static boolean isNeoForgeClient() {
        return FMLEnvironment.getDist() == Dist.CLIENT;
    }
    *///? } else if neoforge {
    /*private static boolean isNeoForgeClient() {
        return FMLEnvironment.dist == Dist.CLIENT;
    }
    *///? }

    //? if fabric && >=26.1 {
    /*private static void registerFabricWorldAndChunkEvents() {
        ServerLevelEvents.UNLOAD.register((server, world) -> {
            EntityQueryIndex.onLevelUnload(world);
            CrammingDispatcher.onLevelUnload(world);
            EntitySoAManager.onLevelUnload(world);
            VillagePoiFastPath.onLevelUnload(world);
        });
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk, generated) -> PathingEvents.onChunkChanged(world, chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> PathingEvents.onChunkChanged(world, chunk));
    }
    *///? } else if fabric {
    /*private static void registerFabricWorldAndChunkEvents() {
        ServerWorldEvents.UNLOAD.register((server, world) -> {
            EntityQueryIndex.onLevelUnload(world);
            CrammingDispatcher.onLevelUnload(world);
            EntitySoAManager.onLevelUnload(world);
            VillagePoiFastPath.onLevelUnload(world);
        });
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> PathingEvents.onChunkChanged(world, chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> PathingEvents.onChunkChanged(world, chunk));
    }
    *///? }

    public static String version() {
        return BuildInfo.VERSION;
    }

    private static final class BuildInfo {
        private static final String VERSION = load();

        private static String load() {
            try (InputStream in = Nephritis.class.getResourceAsStream("/nephritis-build.properties")) {
                if (in == null) return "unknown";
                Properties properties = new Properties();
                properties.load(in);
                return properties.getProperty("version", "unknown");
            } catch (IOException e) {
                return "unknown";
            }
        }
    }
}
