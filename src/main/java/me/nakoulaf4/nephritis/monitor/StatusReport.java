package me.nakoulaf4.nephritis.monitor;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.config.NephritisConfig;
import me.nakoulaf4.nephritis.entity.ColliderSkip;
import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.CubeCollisionFastPath;
import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import me.nakoulaf4.nephritis.entity.ItemMergeFastPath;
import me.nakoulaf4.nephritis.entity.SensingCache;
import me.nakoulaf4.nephritis.entity.SupportingBlockFastPath;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import me.nakoulaf4.nephritis.network.NetworkMetrics;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;

import java.io.IOException;
import java.io.InputStream;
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
        lines.add("Native backend: " + NativeBridge.backendName() + " (transport=" + NativeBridge.transportName() + ")");
        lines.add("Native library: " + NativeBridge.nativeDescription());
        lines.add("Host: " + System.getProperty("os.name", "unknown") + " " + System.getProperty("os.arch", "unknown"));
        lines.add("Lithium-port compat: " + NephritisMixinPlugin.statusSummary());
        lines.add("Mod compat: " + NephritisMixinPlugin.compatSummary());
        lines.add("Cramming: " + (CrammingDispatcher.isEnabled() ? "ON" : "OFF")
            + ", backend=" + CrammingDispatcher.backendStatus());
        lines.add("EntitySoA: " + EntitySoAManager.status());
        lines.add("AABB SIMD kernel: " + NativeBridge.aabbKernel());
        lines.add("EntityQuery: " + EntityQueryIndex.status());
        lines.add("ColliderSkip: " + (ColliderSkip.isEnabled() ? "ON" : "OFF"));
        lines.add("SensingCache: " + SensingCache.status());
        lines.add("FluidCheckSkip: " + FluidCheckSkip.status());
        lines.add("SupportingBlockFastPath: " + SupportingBlockFastPath.status());
        lines.add("CubeCollisionFastPath: " + CubeCollisionFastPath.status());
        lines.add("ItemMergeFastPath: " + ItemMergeFastPath.status());
        lines.add("Explosions (OptiTNT): " + ExplosionOptimizer.status());
        lines.add("GaleOptimizations: " + GaleOptimizations.status());
        lines.add("DynamicAiThrottle (DAB): " + DynamicAiThrottle.status());
        lines.add(NetworkMetrics.summary(NephritisMixinPlugin.network()));
        lines.add("Monitor: " + MonitorManager.status());
        lines.add("Pathfinding: " + JpsPathEngine.status());
        lines.addAll(JpsPathEngine.detailLines());
        List<String> mixins = registeredMixins();
        lines.add("Mixins registered in nephritis.mixins.json (" + mixins.size() + "): " + String.join(", ", mixins));
        return lines;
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
