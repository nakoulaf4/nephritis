package me.nakoulaf4.nephritis.monitor;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.chunkforce.PredictiveChunkForce;
import me.nakoulaf4.nephritis.config.NephritisConfig;
import me.nakoulaf4.nephritis.entity.ColliderSkip;
import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import me.nakoulaf4.nephritis.entity.SensingCache;
import me.nakoulaf4.nephritis.entity.SupportingBlockFastPath;
import me.nakoulaf4.nephritis.hopper.HopperHighway;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.nativebridge.NalimBridge;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import me.nakoulaf4.nephritis.pregen.PregenManager;
import me.nakoulaf4.nephritis.redstone.RedstoneOptimizer;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StatusReport {
    private static final Pattern MIXIN_ARRAY = Pattern.compile("\"mixins\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL);
    private static final Pattern STRING = Pattern.compile("\"([^\"]+)\"");

    private StatusReport() {}

    public static List<String> lines() {
        List<String> lines = new ArrayList<>();
        lines.add("Nephritis version: " + Nephritis.version());
        lines.add("Config preset: " + NephritisConfig.activePreset().displayName + " (config/" + NephritisConfig.FILE_NAME + ")");
        lines.add("Native backend: " + NalimBridge.backendName() + " (transport=" + NalimBridge.transportName() + ")");
        lines.add("Nalim: " + NalimBridge.peekStatus() + ", " + jvmFlags());
        lines.add("Native library: " + NalimBridge.nativeDescription());
        lines.add("Host: " + System.getProperty("os.name", "unknown") + " " + System.getProperty("os.arch", "unknown"));
        lines.add("Lithium-port compat: " + NephritisMixinPlugin.statusSummary());
        lines.add("Cramming: " + (CrammingDispatcher.isEnabled() ? "ON" : "OFF")
            + ", backend=" + CrammingDispatcher.backendStatus());
        lines.add("AABB SIMD kernel: " + NalimBridge.aabbKernel());
        lines.add("Redstone: " + RedstoneOptimizer.status());
        lines.add("EntityQuery: " + EntityQueryIndex.status());
        lines.add("ColliderSkip: " + (ColliderSkip.isEnabled() ? "ON" : "OFF"));
        lines.add("SensingCache: " + SensingCache.status());
        lines.add("FluidCheckSkip: " + FluidCheckSkip.status());
        lines.add("SupportingBlockFastPath: " + SupportingBlockFastPath.status());
        lines.add("HopperHighway: " + (HopperHighway.isEnabled() ? "ON" : "OFF (locked)"));
        lines.add("Pregen: " + PregenManager.status());
        lines.add("ChunkForce: " + PredictiveChunkForce.status());
        lines.add("Monitor: " + MonitorManager.status());
        lines.add("Pathfinding: " + JpsPathEngine.status());
        lines.addAll(JpsPathEngine.detailLines());
        List<String> mixins = registeredMixins();
        lines.add("Mixins registered in nephritis.mixins.json (" + mixins.size() + "): " + String.join(", ", mixins));
        return lines;
    }

    private static String jvmFlags() {
        try {
            List<String> arguments = ManagementFactory.getRuntimeMXBean().getInputArguments();
            boolean jvmci = arguments.contains("-XX:+EnableJVMCI");
            boolean agent = arguments.stream().anyMatch(a -> a.startsWith("-javaagent:") && a.contains("nalim"));
            boolean module = ModuleLayer.boot().findModule("jdk.internal.vm.ci").isPresent();
            return "EnableJVMCI=" + jvmci + ", nalimAgent=" + agent + ", jvmciModule=" + module;
        } catch (RuntimeException | LinkageError e) {
            return "jvm flags unavailable";
        }
    }

    private static List<String> registeredMixins() {
        List<String> names = new ArrayList<>();
        try (InputStream in = Nephritis.class.getResourceAsStream("/nephritis.mixins.json")) {
            if (in == null) return names;
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher array = MIXIN_ARRAY.matcher(json);
            if (!array.find()) return names;
            Matcher entry = STRING.matcher(array.group(1));
            while (entry.find()) names.add(entry.group(1));
        } catch (IOException ignored) {
            return names;
        }
        return names;
    }
}
