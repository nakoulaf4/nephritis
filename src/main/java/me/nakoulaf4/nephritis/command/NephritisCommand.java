package me.nakoulaf4.nephritis.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import me.nakoulaf4.nephritis.config.NephritisConfig;
import me.nakoulaf4.nephritis.config.NephritisPreset;
import me.nakoulaf4.nephritis.entity.ColliderSkip;
import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import me.nakoulaf4.nephritis.entity.ItemMergeFastPath;
import me.nakoulaf4.nephritis.entity.SensingCache;
import me.nakoulaf4.nephritis.entity.SupportingBlockFastPath;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.monitor.MonitorManager;
import me.nakoulaf4.nephritis.monitor.StatusReport;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import me.nakoulaf4.nephritis.network.NetworkMetrics;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class NephritisCommand {
    private NephritisCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("nephritis")
            //? if >=1.21.11 {
            /*.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
            *///? } else {
            .requires(source -> source.hasPermission(2))
            //? }
            .then(Commands.literal("status").executes(ctx -> fullStatus(ctx.getSource())))
            .then(Commands.literal("preset")
                .then(Commands.literal("list").executes(ctx -> listPresets(ctx.getSource())))
                .then(Commands.literal("apply")
                    .then(Commands.literal("balanced").executes(ctx -> applyPreset(ctx.getSource(), NephritisPreset.BALANCED)))
                    .then(Commands.literal("max_performance").executes(ctx -> applyPreset(ctx.getSource(), NephritisPreset.MAX_PERFORMANCE)))
                    .then(Commands.literal("vanilla_safe").executes(ctx -> applyPreset(ctx.getSource(), NephritisPreset.VANILLA_SAFE)))
                    .then(Commands.literal("compatibility").executes(ctx -> applyPreset(ctx.getSource(), NephritisPreset.COMPATIBILITY)))))
            .then(Commands.literal("config")
                .then(Commands.literal("show").executes(ctx -> showConfig(ctx.getSource())))
                .then(Commands.literal("save").executes(ctx -> saveConfig(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> reloadConfig(ctx.getSource()))))
            .then(Commands.literal("cramming")
                .then(Commands.literal("on").executes(ctx -> set(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> set(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("backend")
                    .then(Commands.literal("native").executes(ctx -> backend(ctx.getSource(), true)))
                    .then(Commands.literal("java").executes(ctx -> backend(ctx.getSource(), false)))
                    .then(Commands.literal("status").executes(ctx -> backendStatus(ctx.getSource())))))
            .then(Commands.literal("entityquery")
                .then(Commands.literal("cache")
                    .then(Commands.literal("on").executes(ctx -> entityCache(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> entityCache(ctx.getSource(), false)))
                    .then(Commands.literal("status").executes(ctx -> entityCacheStatus(ctx.getSource())))
                    .then(Commands.literal("reset").executes(ctx -> resetEntityOracle(ctx.getSource()))))
                .then(Commands.literal("colliderskip")
                    .then(Commands.literal("on").executes(ctx -> colliderSkip(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> colliderSkip(ctx.getSource(), false)))
                    .then(Commands.literal("status").executes(ctx -> colliderStatus(ctx.getSource())))))
            .then(Commands.literal("sensing")
                .then(Commands.literal("on").executes(ctx -> sensingToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> sensingToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> sensingStatus(ctx.getSource()))))
            .then(Commands.literal("fluidskip")
                .then(Commands.literal("on").executes(ctx -> fluidSkipToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> fluidSkipToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> fluidSkipStatus(ctx.getSource()))))
            .then(Commands.literal("supportfast")
                .then(Commands.literal("on").executes(ctx -> supportFastToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> supportFastToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> supportFastStatus(ctx.getSource()))))
            .then(Commands.literal("itemmerge")
                .then(Commands.literal("on").executes(ctx -> itemMergeToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> itemMergeToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> itemMergeStatus(ctx.getSource()))))
            .then(Commands.literal("explosions")
                .then(Commands.literal("on").executes(ctx -> explosionsToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> explosionsToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> explosionsStatus(ctx.getSource())))
                .then(Commands.literal("verify")
                    .then(Commands.literal("on").executes(ctx -> explosionsVerify(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> explosionsVerify(ctx.getSource(), false)))))
            .then(Commands.literal("gale")
                .then(Commands.literal("on").executes(ctx -> galeToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> galeToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> galeStatus(ctx.getSource()))))
            .then(Commands.literal("dab")
                .then(Commands.literal("on").executes(ctx -> dabToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> dabToggle(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> dabStatus(ctx.getSource())))
                .then(Commands.literal("startdist")
                    .then(Commands.argument("blocks", IntegerArgumentType.integer(12, 64))
                        .executes(ctx -> dabStartDist(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "blocks")))))
                .then(Commands.literal("maxfreq")
                    .then(Commands.argument("ticks", IntegerArgumentType.integer(2, 40))
                        .executes(ctx -> dabMaxFreq(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "ticks"))))))
            .then(PathingCommand.node())
            .then(Commands.literal("network")
                .executes(ctx -> networkStatus(ctx.getSource()))
                .then(Commands.literal("status").executes(ctx -> networkStatus(ctx.getSource())))
                .then(Commands.literal("reset").executes(ctx -> networkReset(ctx.getSource()))))
            .then(Commands.literal("soa")
                .executes(ctx -> soaStatus(ctx.getSource()))
                .then(Commands.literal("status").executes(ctx -> soaStatus(ctx.getSource())))
                .then(Commands.literal("on").executes(ctx -> soaToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> soaToggle(ctx.getSource(), false)))
                .then(Commands.literal("verify")
                    .then(Commands.literal("on").executes(ctx -> soaVerify(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> soaVerify(ctx.getSource(), false))))
                .then(Commands.literal("threshold")
                    .then(Commands.argument("count", IntegerArgumentType.integer(0, 4096))
                        .executes(ctx -> soaThreshold(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count"))))))
            .then(Commands.literal("log")
                .then(Commands.literal("monitors")
                    .then(Commands.literal("on").executes(ctx -> monitorToggle(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> monitorToggle(ctx.getSource(), false)))
                    .then(Commands.literal("status").executes(ctx -> monitorStatus(ctx.getSource())))))
        );
    }

    private static int fullStatus(CommandSourceStack source) {
        for (String line : StatusReport.lines()) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static int networkStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(NetworkMetrics.summary(NephritisMixinPlugin.network())), false);
        return 1;
    }

    private static int networkReset(CommandSourceStack source) {
        NetworkMetrics.reset();
        source.sendSuccess(() -> Component.literal("Nephritis network counters reset."), true);
        return 1;
    }

    private static int soaStatus(CommandSourceStack source) {
        for (String line : EntitySoAManager.detailLines()) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return EntitySoAManager.isEnabled() ? 1 : 0;
    }

    private static int soaToggle(CommandSourceStack source, boolean value) {
        EntitySoAManager.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis SoA: " + EntitySoAManager.status()), true);
        return 1;
    }

    private static int soaVerify(CommandSourceStack source, boolean value) {
        EntitySoAManager.setVerifyMode(value);
        source.sendSuccess(() -> Component.literal("Nephritis SoA verify mode: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int soaThreshold(CommandSourceStack source, int threshold) {
        EntitySoAManager.setBreakEvenThreshold(threshold);
        source.sendSuccess(() -> Component.literal("Nephritis SoA break-even threshold: " + threshold), true);
        return 1;
    }

    private static int sensingToggle(CommandSourceStack source, boolean value) {
        SensingCache.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis sensing LoS cache: " + SensingCache.status()), true);
        return 1;
    }

    private static int sensingStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis sensing LoS cache: " + SensingCache.status()), false);
        return SensingCache.isEnabled() ? 1 : 0;
    }

    private static int fluidSkipToggle(CommandSourceStack source, boolean value) {
        FluidCheckSkip.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis fluid check skip: " + FluidCheckSkip.status()), true);
        return 1;
    }

    private static int fluidSkipStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis fluid check skip: " + FluidCheckSkip.status()), false);
        return FluidCheckSkip.isEnabled() ? 1 : 0;
    }

    private static int supportFastToggle(CommandSourceStack source, boolean value) {
        SupportingBlockFastPath.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis supporting block fast-path: " + SupportingBlockFastPath.status()), true);
        return 1;
    }

    private static int supportFastStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis supporting block fast-path: " + SupportingBlockFastPath.status()), false);
        return SupportingBlockFastPath.isEnabled() ? 1 : 0;
    }

    private static int itemMergeToggle(CommandSourceStack source, boolean value) {
        ItemMergeFastPath.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis item merge fast-skip: " + ItemMergeFastPath.status()), true);
        return 1;
    }

    private static int itemMergeStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis item merge fast-skip: " + ItemMergeFastPath.status()), false);
        return ItemMergeFastPath.isEnabled() ? 1 : 0;
    }

    private static int explosionsToggle(CommandSourceStack source, boolean value) {
        ExplosionOptimizer.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis explosions: " + ExplosionOptimizer.status()), true);
        return 1;
    }

    private static int explosionsVerify(CommandSourceStack source, boolean value) {
        ExplosionOptimizer.setVerify(value);
        source.sendSuccess(() -> Component.literal("Nephritis explosions: " + ExplosionOptimizer.status()), true);
        return 1;
    }

    private static int explosionsStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis explosions: " + ExplosionOptimizer.status()), false);
        return ExplosionOptimizer.isEnabled() ? 1 : 0;
    }

    private static int galeToggle(CommandSourceStack source, boolean value) {
        GaleOptimizations.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis Gale optimizations: " + GaleOptimizations.status()), true);
        return 1;
    }

    private static int galeStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis Gale optimizations: " + GaleOptimizations.status()), false);
        return GaleOptimizations.isEnabled() ? 1 : 0;
    }

    private static int dabToggle(CommandSourceStack source, boolean value) {
        DynamicAiThrottle.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis DAB: " + DynamicAiThrottle.status()), true);
        return 1;
    }

    private static int dabStartDist(CommandSourceStack source, int blocks) {
        DynamicAiThrottle.setStartDistance(blocks);
        source.sendSuccess(() -> Component.literal("Nephritis DAB: " + DynamicAiThrottle.status()), true);
        return 1;
    }

    private static int dabMaxFreq(CommandSourceStack source, int ticks) {
        DynamicAiThrottle.setMaxTickFreq(ticks);
        source.sendSuccess(() -> Component.literal("Nephritis DAB: " + DynamicAiThrottle.status()), true);
        return 1;
    }

    private static int dabStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis DAB: " + DynamicAiThrottle.status()), false);
        return DynamicAiThrottle.isEnabled() ? 1 : 0;
    }

    private static int listPresets(CommandSourceStack source) {
        NephritisPreset active = NephritisConfig.activePreset();
        source.sendSuccess(() -> Component.literal("Active Nephritis preset: " + active.displayName + " (" + active.id + ")"), false);
        for (NephritisPreset p : NephritisPreset.selectable()) {
            String marker = (p == active) ? "* " : "  ";
            source.sendSuccess(() -> Component.literal(marker + p.id + " [" + p.displayName + "] - " + p.description), false);
        }
        return 1;
    }

    private static int applyPreset(CommandSourceStack source, NephritisPreset preset) {
        NephritisConfig.applyPreset(preset, true);
        source.sendSuccess(() -> Component.literal("Nephritis preset applied & saved: " + preset.displayName + " (" + preset.id + ")"), true);
        return 1;
    }

    private static int showConfig(CommandSourceStack source) {
        for (String line : NephritisConfig.summaryLines()) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static int saveConfig(CommandSourceStack source) {
        boolean ok = NephritisConfig.captureRuntimeAndSave();
        if (ok) {
            source.sendSuccess(() -> Component.literal("Nephritis config saved to config/" + NephritisConfig.FILE_NAME
                + " (preset=" + NephritisConfig.activePreset().displayName + ")"), true);
            return 1;
        }
        source.sendFailure(Component.literal("Failed to save Nephritis config."));
        return 0;
    }

    private static int reloadConfig(CommandSourceStack source) {
        boolean ok = NephritisConfig.reload();
        if (ok) {
            source.sendSuccess(() -> Component.literal("Nephritis config reloaded from config/" + NephritisConfig.FILE_NAME
                + " (preset=" + NephritisConfig.activePreset().displayName + ")"), true);
            return 1;
        }
        source.sendFailure(Component.literal("Failed to reload Nephritis config."));
        return 0;
    }

    private static int set(CommandSourceStack source, boolean value) {
        CrammingDispatcher.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis cramming: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        boolean state = CrammingDispatcher.isEnabled();
        source.sendSuccess(() -> Component.literal("Nephritis cramming is " + (state ? "ON" : "OFF")), false);
        return state ? 1 : 0;
    }

    private static int backend(CommandSourceStack source, boolean useNative) {
        CrammingDispatcher.setNativePreferred(useNative);
        String active = CrammingDispatcher.backendStatus();
        source.sendSuccess(() -> Component.literal("Nephritis cramming backend: " + active), true);
        return 1;
    }

    private static int entityCache(CommandSourceStack source, boolean value) {
        if (value) {
            EntityQueryIndex.setEnabled(true);
            EntityQueryIndex.setCandidatesEnabled(true);
            if (!EntityQueryIndex.isCandidatesEnabled()) {
                source.sendFailure(Component.literal("Nephritis entity query cache remains OFF: " + EntityQueryIndex.status()));
                return 0;
            }
            source.sendSuccess(() -> Component.literal("Nephritis entity query cache: ON (" + EntityQueryIndex.status() + ")"), true);
            return 1;
        }
        EntityQueryIndex.setCandidatesEnabled(false);
        source.sendSuccess(() -> Component.literal("Nephritis entity query cache: OFF (" + EntityQueryIndex.status() + ")"), true);
        return 1;
    }

    private static int entityCacheStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis entity query: " + EntityQueryIndex.status()), false);
        return EntityQueryIndex.isCandidatesEnabled() ? 1 : 0;
    }

    private static int resetEntityOracle(CommandSourceStack source) {
        EntityQueryIndex.resetOracle();
        source.sendSuccess(() -> Component.literal("Nephritis entity query oracle reset (" + EntityQueryIndex.status() + ")"), true);
        return 1;
    }

    private static int colliderSkip(CommandSourceStack source, boolean value) {
        ColliderSkip.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis collider skip: "
            + (ColliderSkip.isEnabled() ? "ON" : "OFF")), true);
        return 1;
    }

    private static int colliderStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis collider skip: "
            + (ColliderSkip.isEnabled() ? "ON" : "OFF")), false);
        return ColliderSkip.isEnabled() ? 1 : 0;
    }

    private static int monitorToggle(CommandSourceStack source, boolean value) {
        MonitorManager.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis log monitors: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int monitorStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis log monitors: " + MonitorManager.status()), false);
        return MonitorManager.isEnabled() ? 1 : 0;
    }

    private static int backendStatus(CommandSourceStack source) {
        boolean ready = NativeBridge.isAvailable();
        String msg = "Nephritis cramming backend: " + CrammingDispatcher.backendStatus()
            + " (transport=" + NativeBridge.transportName() + ", nativeAvailable=" + ready + ")";
        source.sendSuccess(() -> Component.literal(msg), false);
        return ready ? 1 : 0;
    }
}
