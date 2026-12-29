package me.nakoulaf4.nephritis.client;

import me.nakoulaf4.nephritis.Nephritis;
import me.nakoulaf4.nephritis.config.NephritisConfig;
import me.nakoulaf4.nephritis.config.NephritisPreset;
import me.nakoulaf4.nephritis.entity.ColliderSkip;
import me.nakoulaf4.nephritis.entity.CrammingDispatcher;
import me.nakoulaf4.nephritis.entity.DynamicAiThrottle;
import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.entity.FluidCheckSkip;
import me.nakoulaf4.nephritis.entity.ItemMergeFastPath;
import me.nakoulaf4.nephritis.entity.SensingCache;
import me.nakoulaf4.nephritis.entity.CubeCollisionFastPath;
import me.nakoulaf4.nephritis.entity.SupportingBlockFastPath;
import me.nakoulaf4.nephritis.explosion.ExplosionOptimizer;
import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.monitor.MonitorManager;
import me.nakoulaf4.nephritis.nativebridge.NativeBridge;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import net.minecraft.ChatFormatting;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
*///? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class NephritisConfigScreen extends Screen {
    private static final int TAB_PATHFINDING = 0;
    private static final int TAB_ENTITIES = 1;
    private static final int TAB_COMPAT = 2;

    private static final String[] LITHIUM_MODES = { "auto", "force", "off" };

    private final Screen parent;
    private final Draft draft;
    private int activeTab = TAB_PATHFINDING;
    private String flashNotice = "";
    private long flashUntilMs = 0L;

    public NephritisConfigScreen(Screen parent) {
        super(Component.literal("Nephritis Configuration"));
        this.parent = parent;
        this.draft = Draft.fromCurrent();
    }

    @Override
    protected void init() {
        clearWidgets();

        int panelW = Math.min(this.width - 20, 420);
        int left = (this.width - panelW) / 2;
        int colGap = 10;
        int colW = (panelW - colGap) / 2;
        int col1 = left;
        int col2 = left + colW + colGap;

        NephritisPreset active = draft.detectPreset();
        NephritisPreset[] presets = NephritisPreset.selectable();
        int presetGap = 4;
        int presetW = (panelW - presetGap * (presets.length - 1)) / presets.length;
        int presetY = 34;
        for (int i = 0; i < presets.length; i++) {
            NephritisPreset p = presets[i];
            boolean selected = p == active;
            Component label = selected
                ? Component.literal("\u2605 " + p.displayName).withStyle(ChatFormatting.GREEN)
                : Component.literal(p.displayName);
            int px = left + i * (presetW + presetGap);
            addRenderableWidget(Button.builder(label, btn -> {
                draft.applyPreset(p);
                flash("Preset selected: " + p.displayName + " (click Save & Apply)");
                init();
            }).bounds(px, presetY, presetW, 18)
              .tooltip(Tooltip.create(Component.literal(p.description)))
              .build());
        }

        int tabY = 66;
        int tabGap = 4;
        int tabW = (panelW - tabGap * 2) / 3;
        String[] tabNames = { "Pathfinding", "Entities & AI", "Compat & Tuning" };
        for (int t = 0; t < tabNames.length; t++) {
            final int tabIdx = t;
            boolean sel = (activeTab == t);
            Component label = sel
                ? Component.literal("[ " + tabNames[t] + " ]").withStyle(ChatFormatting.AQUA)
                : Component.literal(tabNames[t]).withStyle(ChatFormatting.GRAY);
            addRenderableWidget(Button.builder(label, btn -> {
                activeTab = tabIdx;
                init();
            }).bounds(left + t * (tabW + tabGap), tabY, tabW, 18).build());
        }

        int row0 = 92;
        int rowStep = 22;

        if (activeTab == TAB_PATHFINDING) {
            addToggle(col1, row0, colW, "JPS Pathfinding", draft.pathfindingEnabled,
                "Enable Nephritis weighted JPS pathfinding engine (OFF = vanilla A*).",
                v -> { draft.pathfindingEnabled = v; init(); });
            addToggle(col2, row0, colW, "Path Smoothing", draft.pathfindingSmooth,
                "Straighten staircase paths over plain flat floors.",
                v -> { draft.pathfindingSmooth = v; init(); });

            addToggle(col1, row0 + rowStep, colW, "Shared Cell Cache", draft.pathfindingCache,
                "Share classified block cells across mobs of the same kind.",
                v -> { draft.pathfindingCache = v; init(); });
            addToggle(col2, row0 + rowStep, colW, "Async GoalField", draft.asyncPathfinding,
                "Build GoalFields off-thread on immutable snapshots with guaranteed sync fallback.",
                v -> { draft.asyncPathfinding = v; init(); });

            addToggle(col1, row0 + rowStep * 2, colW, "GoalField (Crowd)", draft.goalFieldEnabled,
                "Build one shared reverse shortest-path tree when crowds chase the same target.",
                v -> { draft.goalFieldEnabled = v; init(); });
            addToggle(col2, row0 + rowStep * 2, colW, "Partial GoalField", draft.goalFieldPartialEnabled,
                "Also share reverse shortest-path trees for unreachable/caged targets.",
                v -> { draft.goalFieldPartialEnabled = v; init(); });

            int wStep = (int) Math.round((draft.pathfindingWeight - 1.0) / 0.05);
            addRenderableWidget(new IntStepSlider(
                col1, row0 + rowStep * 3, colW, 20, 0, 40, wStep,
                s -> String.format(Locale.ROOT, "Weight: %.2f", 1.0 + s * 0.05),
                s -> draft.pathfindingWeight = Math.round((1.0 + s * 0.05) * 100.0) / 100.0,
                "Heuristic weight: 1.00 = strictly optimal, 1.50 = vanilla-like & fast."
            ));

            int slotStep = Math.max(1, Math.min(64, (draft.goalFieldSlots + 8) / 16));
            addRenderableWidget(new IntStepSlider(
                col2, row0 + rowStep * 3, colW, 20, 1, 64, slotStep,
                s -> "GoalField Slots: " + (s * 16),
                s -> draft.goalFieldSlots = s * 16,
                "Compact LRU GoalField slots per mob kind (higher values cover moving target tracks)."
            ));

            int nodeStep = Math.max(1, Math.min(32, (draft.goalFieldMaxNodes + 128) / 256));
            addRenderableWidget(new IntStepSlider(
                col1, row0 + rowStep * 4, colW, 20, 1, 32, nodeStep,
                s -> "GoalField Nodes: " + (s * 256),
                s -> draft.goalFieldMaxNodes = s * 256,
                "Max reverse-Dijkstra nodes expanded per GoalField build."
            ));

            int ttlStep = Math.max(1, Math.min(100, (draft.pathfindingCacheTtl + 30) / 60));
            addRenderableWidget(new IntStepSlider(
                col2, row0 + rowStep * 4, colW, 20, 1, 100, ttlStep,
                s -> "Cache TTL: " + (s * 60) + "t",
                s -> draft.pathfindingCacheTtl = s * 60,
                "Max shared cell cache age in ticks before refreshing (20 ticks = 1 sec)."
            ));

        } else if (activeTab == TAB_ENTITIES) {
            addToggle(col1, row0, colW, "Cramming Batching", draft.crammingEnabled,
                "Batch mob-pushing / entity cramming once per tick.",
                v -> { draft.crammingEnabled = v; init(); });
            addRenderableWidget(Button.builder(
                Component.literal("Cramming Backend: ")
                    .append(Component.literal(draft.crammingNative ? "Native (Rust)" : "Java")
                        .withStyle(draft.crammingNative ? ChatFormatting.GREEN : ChatFormatting.YELLOW)),
                btn -> { draft.crammingNative = !draft.crammingNative; init(); }
            ).bounds(col2, row0, colW, 20)
             .tooltip(Tooltip.create(Component.literal("Prefer native Rust JNI cramming solver over Java fallback.")))
             .build());

            addToggle(col1, row0 + rowStep, colW, "EntityQuery Cache", draft.entityQueryCache,
                "Outer gate for the spatial AabbGrid entity index and empty typed-query fast-skip.",
                v -> {
                    draft.entityQueryCache = v;
                    if (!v) draft.entityQueryCandidates = false;
                    init();
                });
            addToggle(col2, row0 + rowStep, colW, "Query Candidates", draft.entityQueryCandidates,
                "Serve Level#getEntities via AabbGrid candidates (guarded by vanilla oracle).",
                v -> {
                    draft.entityQueryCandidates = v;
                    if (v) draft.entityQueryCache = true;
                    init();
                });

            addToggle(col1, row0 + rowStep * 2, colW, "ColliderSkip", draft.colliderSkip,
                "Fast-skip empty entity collision checks without @Redirect.",
                v -> { draft.colliderSkip = v; init(); });
            addToggle(col2, row0 + rowStep * 2, colW, "Sensing & Fast LoS", draft.sensingCache,
                "Zero-alloc DDA line-of-sight raycaster + per-mob Sensing cache.",
                v -> { draft.sensingCache = v; init(); });

            addToggle(col1, row0 + rowStep * 3, colW, "Fluid Section Skip", draft.fluidCheckSkip,
                "Skip entity fluid checks when overlapping chunk sections contain zero fluid blocks.",
                v -> { draft.fluidCheckSkip = v; init(); });
            addToggle(col2, row0 + rowStep * 3, colW, "Support Block FastPath", draft.supportingBlockFastPath,
                "Fast O(1) full-cube check for CollisionGetter#findSupportingBlock.",
                v -> { draft.supportingBlockFastPath = v; init(); });

            addToggle(col1, row0 + rowStep * 4, colW, "Item Merge Fast-Skip", draft.itemMergeFastPath,
                "Skip ItemEntity#mergeWithNeighbours when no other ItemEntity is within 0.5 blocks.",
                v -> { draft.itemMergeFastPath = v; init(); });
            addToggle(col2, row0 + rowStep * 4, colW, "Distance AI (DAB)", draft.dabEnabled,
                "Slow down distant mob AI decisions while keeping movement, swimming, and mob farms active.",
                v -> { draft.dabEnabled = v; init(); });

        } else {
            addCycle(col1, row0, colW, "Lithium Compat*", draft.lithiumCompat, LITHIUM_MODES,
                "Auto-yield overlapping mixins to Harium/Radium/Canary/Lithium. *Requires restart to change Mixins.",
                v -> { draft.lithiumCompat = v; init(); });
            addToggle(col2, row0, colW, "Path Distance LOD", draft.distanceLod,
                "Scale down pathfinding node budget for mobs far from any player (>32 / >64 blocks).",
                v -> { draft.distanceLod = v; init(); });

            addRenderableWidget(new IntStepSlider(
                col1, row0 + rowStep, colW, 20, 12, 64, draft.dabStartDistance,
                s -> "DAB Start Dist: " + s + " bl",
                s -> draft.dabStartDistance = s,
                "Distance in blocks from nearest player before DAB begins throttling mob AI."
            ));
            addRenderableWidget(new IntStepSlider(
                col2, row0 + rowStep, colW, 20, 2, 40, draft.dabMaxTickFreq,
                s -> "DAB Max Freq: 1/" + s + "t",
                s -> draft.dabMaxTickFreq = s,
                "Maximum ticks between AI updates for very distant mobs when DAB is ON."
            ));

            addToggle(col1, row0 + rowStep * 2, colW, "Monitor Logs", draft.logMonitors,
                "Write periodic 100-tick MSPT & subsystem summaries to latest.log.",
                v -> { draft.logMonitors = v; init(); });
            addToggle(col2, row0 + rowStep * 2, colW, "Path Verify (Oracle)", draft.pathVerify,
                "Check every returned path against vanilla getNeighbors (diagnostic; adds CPU cost).",
                v -> { draft.pathVerify = v; init(); });

            addToggle(col1, row0 + rowStep * 3, colW, "Path Compare (A/B)", draft.pathCompare,
                "Run vanilla A* alongside JPS for timing comparison (diagnostic; high CPU cost).",
                v -> { draft.pathCompare = v; init(); });
            addRenderableWidget(Button.builder(
                Component.literal("Clear Path Cache / Reset Oracle"),
                btn -> {
                    JpsPathEngine.clearCache();
                    EntityQueryIndex.resetOracle();
                    flash("Pathfinding caches cleared & EntityQuery oracle reset.");
                }
            ).bounds(col2, row0 + rowStep * 3, colW, 20)
             .tooltip(Tooltip.create(Component.literal("Drops shared path caches & resets EntityQuery oracle.")))
             .build());

            addToggle(col1, row0 + rowStep * 4, colW, "Cube Collide FastPath", draft.cubeCollisionFastPath,
                "Primitive full-cube Entity#collide solver without VoxelShape allocations.",
                v -> { draft.cubeCollisionFastPath = v; init(); });
            addToggle(col2, row0 + rowStep * 4, colW, "Fast Explosions", draft.fastExplosions,
                "Bit-exact OptiTNT explosion raycast & exposure optimizer (same blocks, order, RNG, and damage).",
                v -> { draft.fastExplosions = v; init(); });
        }

        int footerY = this.height - 26;
        int saveW = 128;
        int resetW = 112;
        int cancelW = 92;
        int footGap = 8;
        int totalFootW = saveW + resetW + cancelW + footGap * 2;
        int footX = (this.width - totalFootW) / 2;

        addRenderableWidget(Button.builder(
            Component.literal("Save & Apply").withStyle(ChatFormatting.GREEN),
            btn -> {
                draft.commitAndSave();
                if (this.minecraft != null) this.minecraft.setScreen(parent);
            }
        ).bounds(footX, footerY, saveW, 20)
         .tooltip(Tooltip.create(Component.literal("Persist to config/nephritis-common.toml and apply live immediately.")))
         .build());

        addRenderableWidget(Button.builder(
            Component.literal("Reset Defaults"),
            btn -> {
                draft.applyPreset(NephritisPreset.BALANCED);
                draft.pathVerify = false;
                draft.pathCompare = false;
                flash("Reset draft to Balanced defaults (click Save & Apply)");
                init();
            }
        ).bounds(footX + saveW + footGap, footerY, resetW, 20).build());

        addRenderableWidget(Button.builder(
            Component.literal("Cancel"),
            btn -> onClose()
        ).bounds(footX + saveW + footGap + resetW + footGap, footerY, cancelW, 20).build());
    }

    private void addToggle(int x, int y, int w, String label, boolean current, String tip, java.util.function.Consumer<Boolean> onToggle) {
        Component text = Component.literal(label + ": ")
            .append(Component.literal(current ? "ON" : "OFF")
                .withStyle(current ? ChatFormatting.GREEN : ChatFormatting.RED));
        addRenderableWidget(Button.builder(text, btn -> onToggle.accept(!current))
            .bounds(x, y, w, 20)
            .tooltip(Tooltip.create(Component.literal(tip)))
            .build());
    }

    private void addCycle(int x, int y, int w, String label, String current, String[] options, String tip,
                          java.util.function.Consumer<String> onCycle) {
        Component text = Component.literal(label + ": ")
            .append(Component.literal(current).withStyle(ChatFormatting.YELLOW));
        addRenderableWidget(Button.builder(text, btn -> {
            int idx = 0;
            for (int i = 0; i < options.length; i++) {
                if (options[i].equalsIgnoreCase(current)) {
                    idx = (i + 1) % options.length;
                    break;
                }
            }
            onCycle.accept(options[idx]);
        }).bounds(x, y, w, 20)
          .tooltip(Tooltip.create(Component.literal(tip)))
          .build());
    }

    private void flash(String message) {
        this.flashNotice = message;
        this.flashUntilMs = System.currentTimeMillis() + 3500L;
    }

    //? if >=26.1 {
    /*@Override
    public void extractBackground(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(gui, mouseX, mouseY, partialTick);
        int panelW = Math.min(this.width - 20, 420);
        int left = (this.width - panelW) / 2;
        int panelTop = 87;
        int panelBottom = this.height - 32;
        gui.fill(left - 6, panelTop, left + panelW + 6, panelBottom, 0x66000000);
        gui.fill(left - 6, panelTop, left + panelW + 6, panelTop + 1, 0x8855FFFF);
        gui.fill(left - 6, panelBottom - 1, left + panelW + 6, panelBottom, 0x55FFFFFF);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(gui, mouseX, mouseY, partialTick);

        int panelW = Math.min(this.width - 20, 420);
        int left = (this.width - panelW) / 2;
        int panelBottom = this.height - 32;

        gui.centeredText(this.font,
            Component.literal("Nephritis " + Nephritis.version() + " - Configuration").withStyle(ChatFormatting.BOLD),
            this.width / 2, 8, 0xFFFFFFFF);

        NephritisPreset active = draft.detectPreset();
        String statusLine = "Native: " + NativeBridge.backendName()
            + " (" + NativeBridge.aabbKernel() + ")  |  Lithium: "
            + (NephritisMixinPlugin.isLithiumCompatActive() ? NephritisMixinPlugin.detectedLithiumPort() : "none")
            + "  |  Preset: " + active.displayName;
        gui.centeredText(this.font, statusLine, this.width / 2, 20, 0xFFA0E8FF);

        String subLine = (System.currentTimeMillis() < flashUntilMs && !flashNotice.isEmpty())
            ? flashNotice
            : active.description;
        int subColor = (System.currentTimeMillis() < flashUntilMs && !flashNotice.isEmpty()) ? 0xFF55FF55 : 0xFFB8B8B8;
        gui.centeredText(this.font, trimToWidth(subLine, panelW), this.width / 2, 55, subColor);

        if (activeTab == TAB_COMPAT) {
            int infoY = 184;
            if (infoY + 34 < panelBottom) {
                gui.text(this.font, "Native backend: " + NativeBridge.backendName()
                    + " (transport=" + NativeBridge.transportName() + ", SIMD=" + NativeBridge.aabbKernel() + ")",
                    left + 2, infoY, 0xFFE0E0E0, false);
                gui.text(this.font, "Lithium-port compat: " + trimToWidth(NephritisMixinPlugin.statusSummary(), panelW - 115),
                    left + 2, infoY + 12, 0xFFB8E6FF, false);
                gui.text(this.font, "Config file: config/" + NephritisConfig.FILE_NAME + "   (*restart needed for Lithium Compat)",
                    left + 2, infoY + 24, 0xFFA0A0A0, false);
            }
        }
    }
    *///? } else if >=1.21.1 {
    /*@Override
    public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(gui, mouseX, mouseY, partialTick);
        int panelW = Math.min(this.width - 20, 420);
        int left = (this.width - panelW) / 2;
        int panelTop = 87;
        int panelBottom = this.height - 32;
        gui.fill(left - 6, panelTop, left + panelW + 6, panelBottom, 0x66000000);
        gui.fill(left - 6, panelTop, left + panelW + 6, panelTop + 1, 0x8855FFFF);
        gui.fill(left - 6, panelBottom - 1, left + panelW + 6, panelBottom, 0x55FFFFFF);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        super.render(gui, mouseX, mouseY, partialTick);

        int panelW = Math.min(this.width - 20, 420);
        int left = (this.width - panelW) / 2;
        int panelBottom = this.height - 32;

        gui.drawCenteredString(this.font,
            Component.literal("Nephritis " + Nephritis.version() + " - Configuration").withStyle(ChatFormatting.BOLD),
            this.width / 2, 8, 0xFFFFFFFF);

        NephritisPreset active = draft.detectPreset();
        String statusLine = "Native: " + NativeBridge.backendName()
            + " (" + NativeBridge.aabbKernel() + ")  |  Lithium: "
            + (NephritisMixinPlugin.isLithiumCompatActive() ? NephritisMixinPlugin.detectedLithiumPort() : "none")
            + "  |  Preset: " + active.displayName;
        gui.drawCenteredString(this.font, statusLine, this.width / 2, 20, 0xFFA0E8FF);

        String subLine = (System.currentTimeMillis() < flashUntilMs && !flashNotice.isEmpty())
            ? flashNotice
            : active.description;
        int subColor = (System.currentTimeMillis() < flashUntilMs && !flashNotice.isEmpty()) ? 0xFF55FF55 : 0xFFB8B8B8;
        gui.drawCenteredString(this.font, trimToWidth(subLine, panelW), this.width / 2, 55, subColor);

        if (activeTab == TAB_COMPAT) {
            int infoY = 184;
            if (infoY + 34 < panelBottom) {
                gui.drawString(this.font, "Native backend: " + NativeBridge.backendName()
                    + " (transport=" + NativeBridge.transportName() + ", SIMD=" + NativeBridge.aabbKernel() + ")",
                    left + 2, infoY, 0xFFE0E0E0, false);
                gui.drawString(this.font, "Lithium-port compat: " + trimToWidth(NephritisMixinPlugin.statusSummary(), panelW - 115),
                    left + 2, infoY + 12, 0xFFB8E6FF, false);
                gui.drawString(this.font, "Config file: config/" + NephritisConfig.FILE_NAME + "   (*restart needed for Lithium Compat)",
                    left + 2, infoY + 24, 0xFFA0A0A0, false);
            }
        }
    }
    *///? } else {
    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui);

        int panelW = Math.min(this.width - 20, 420);
        int left = (this.width - panelW) / 2;
        int panelTop = 87;
        int panelBottom = this.height - 32;

        gui.fill(left - 6, panelTop, left + panelW + 6, panelBottom, 0x66000000);
        gui.fill(left - 6, panelTop, left + panelW + 6, panelTop + 1, 0x8855FFFF);
        gui.fill(left - 6, panelBottom - 1, left + panelW + 6, panelBottom, 0x55FFFFFF);

        gui.drawCenteredString(this.font,
            Component.literal("Nephritis " + Nephritis.version() + " - Configuration").withStyle(ChatFormatting.BOLD),
            this.width / 2, 8, 0xFFFFFFFF);

        NephritisPreset active = draft.detectPreset();
        String statusLine = "Native: " + NativeBridge.backendName()
            + " (" + NativeBridge.aabbKernel() + ")  |  Lithium: "
            + (NephritisMixinPlugin.isLithiumCompatActive() ? NephritisMixinPlugin.detectedLithiumPort() : "none")
            + "  |  Preset: " + active.displayName;
        gui.drawCenteredString(this.font, statusLine, this.width / 2, 20, 0xFFA0E8FF);

        String subLine = (System.currentTimeMillis() < flashUntilMs && !flashNotice.isEmpty())
            ? flashNotice
            : active.description;
        int subColor = (System.currentTimeMillis() < flashUntilMs && !flashNotice.isEmpty()) ? 0xFF55FF55 : 0xFFB8B8B8;
        gui.drawCenteredString(this.font, trimToWidth(subLine, panelW), this.width / 2, 55, subColor);

        if (activeTab == TAB_COMPAT) {
            int infoY = 184;
            if (infoY + 34 < panelBottom) {
                gui.drawString(this.font, "Native backend: " + NativeBridge.backendName()
                    + " (transport=" + NativeBridge.transportName() + ", SIMD=" + NativeBridge.aabbKernel() + ")",
                    left + 2, infoY, 0xFFE0E0E0, false);
                gui.drawString(this.font, "Lithium-port compat: " + trimToWidth(NephritisMixinPlugin.statusSummary(), panelW - 115),
                    left + 2, infoY + 12, 0xFFB8E6FF, false);
                gui.drawString(this.font, "Config file: config/" + NephritisConfig.FILE_NAME + "   (*restart needed for Lithium Compat)",
                    left + 2, infoY + 24, 0xFFA0A0A0, false);
            }
        }

        super.render(gui, mouseX, mouseY, partialTick);
    }
    //? }

    private String trimToWidth(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) return text;
        String ellipsis = "...";
        int target = Math.max(20, maxWidth - this.font.width(ellipsis));
        return this.font.plainSubstrByWidth(text, target) + ellipsis;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    private static final class IntStepSlider extends AbstractSliderButton {
        private final int min;
        private final int max;
        private final IntFunction<String> formatter;
        private final IntConsumer onChange;

        IntStepSlider(int x, int y, int w, int h, int min, int max, int current,
                      IntFunction<String> formatter, IntConsumer onChange, String tooltipText) {
            super(x, y, w, h, Component.empty(),
                max > min ? (double) (Math.max(min, Math.min(max, current)) - min) / (double) (max - min) : 0.0);
            this.min = min;
            this.max = max;
            this.formatter = formatter;
            this.onChange = onChange;
            if (tooltipText != null && !tooltipText.isEmpty()) {
                setTooltip(Tooltip.create(Component.literal(tooltipText)));
            }
            updateMessage();
        }

        private int currentInt() {
            return min + (int) Math.round(this.value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(formatter.apply(currentInt())));
        }

        @Override
        protected void applyValue() {
            onChange.accept(currentInt());
        }
    }

    private static final class Draft {
        boolean pathfindingEnabled;
        double pathfindingWeight;
        boolean pathfindingSmooth;
        boolean pathfindingCache;
        int pathfindingCacheTtl;
        boolean goalFieldEnabled;
        boolean goalFieldPartialEnabled;
        boolean asyncPathfinding;
        boolean distanceLod;
        int goalFieldSlots;
        int goalFieldMaxNodes;

        boolean crammingEnabled;
        boolean crammingNative;
        boolean entityQueryCache;
        boolean entityQueryCandidates;
        boolean colliderSkip;
        boolean sensingCache;
        boolean fluidCheckSkip;
        boolean supportingBlockFastPath;
        boolean itemMergeFastPath;
        boolean cubeCollisionFastPath;
        boolean fastExplosions;
        boolean galeOptimizations;

        boolean dabEnabled;
        int dabStartDistance;
        int dabMaxTickFreq;

        boolean logMonitors;
        String lithiumCompat;
        boolean pathVerify;
        boolean pathCompare;

        static Draft fromCurrent() {
            Draft d = new Draft();
            d.pathfindingEnabled = JpsPathEngine.isEnabled();
            d.pathfindingWeight = JpsPathEngine.getWeight();
            d.pathfindingSmooth = JpsPathEngine.isSmooth();
            d.pathfindingCache = JpsPathEngine.isCache();
            d.pathfindingCacheTtl = (int) Math.max(60L, Math.min(6000L, JpsPathEngine.getCacheTtl()));
            d.goalFieldEnabled = JpsPathEngine.isGoalFieldEnabled();
            d.goalFieldPartialEnabled = JpsPathEngine.isGoalFieldPartialEnabled();
            d.asyncPathfinding = JpsPathEngine.isAsyncPathfinding();
            d.distanceLod = JpsPathEngine.isDistanceLod();
            d.goalFieldSlots = JpsPathEngine.getGoalFieldSlots();
            d.goalFieldMaxNodes = JpsPathEngine.getGoalFieldMaxNodes();

            d.crammingEnabled = CrammingDispatcher.isEnabled();
            d.crammingNative = CrammingDispatcher.isNativePreferred();
            d.entityQueryCache = EntityQueryIndex.isEnabled();
            d.entityQueryCandidates = EntityQueryIndex.isCandidatesEnabled();
            d.colliderSkip = ColliderSkip.isEnabled();
            d.sensingCache = SensingCache.isEnabled();
            d.fluidCheckSkip = FluidCheckSkip.isEnabled();
            d.supportingBlockFastPath = SupportingBlockFastPath.isEnabled();
            d.itemMergeFastPath = ItemMergeFastPath.isEnabled();
            d.cubeCollisionFastPath = CubeCollisionFastPath.isEnabled();
            d.fastExplosions = ExplosionOptimizer.isEnabled();
            d.galeOptimizations = GaleOptimizations.isEnabled();

            d.dabEnabled = DynamicAiThrottle.isEnabled();
            d.dabStartDistance = DynamicAiThrottle.getStartDistance();
            d.dabMaxTickFreq = DynamicAiThrottle.getMaxTickFreq();

            d.logMonitors = MonitorManager.isEnabled();
            d.lithiumCompat = NephritisConfig.isLoaded() ? NephritisConfig.LITHIUM_COMPAT.get() : "auto";
            d.pathVerify = JpsPathEngine.isVerify();
            d.pathCompare = JpsPathEngine.isCompare();
            return d;
        }

        void applyPreset(NephritisPreset p) {
            pathfindingEnabled = p.pathfindingEnabled;
            pathfindingWeight = p.pathfindingWeight;
            pathfindingSmooth = p.pathfindingSmooth;
            pathfindingCache = p.pathfindingCache;
            pathfindingCacheTtl = p.pathfindingCacheTtl;
            goalFieldEnabled = p.goalFieldEnabled;
            goalFieldPartialEnabled = p.goalFieldPartialEnabled;
            asyncPathfinding = p.asyncPathfinding;
            distanceLod = p.distanceLod;
            goalFieldSlots = p.goalFieldSlots;
            goalFieldMaxNodes = p.goalFieldMaxNodes;
            crammingEnabled = p.crammingEnabled;
            crammingNative = p.crammingNative;
            entityQueryCache = p.entityQueryCache;
            entityQueryCandidates = p.entityQueryCandidates;
            colliderSkip = p.colliderSkip;
            sensingCache = p.sensingCache;
            fluidCheckSkip = p.fluidCheckSkip;
            supportingBlockFastPath = p.supportingBlockFastPath;
            itemMergeFastPath = p.itemMergeFastPath;
            cubeCollisionFastPath = p.cubeCollisionFastPath;
            fastExplosions = p.fastExplosions;
            galeOptimizations = p.galeOptimizations;
            dabEnabled = p.dabEnabled;
            dabStartDistance = p.dabStartDistance;
            dabMaxTickFreq = p.dabMaxTickFreq;
            logMonitors = p.logMonitors;
            lithiumCompat = p.lithiumCompat;
        }

        NephritisPreset detectPreset() {
            for (NephritisPreset p : NephritisPreset.selectable()) {
                if (pathfindingEnabled == p.pathfindingEnabled
                    && Math.abs(pathfindingWeight - p.pathfindingWeight) < 1e-4
                    && pathfindingSmooth == p.pathfindingSmooth
                    && pathfindingCache == p.pathfindingCache
                    && pathfindingCacheTtl == p.pathfindingCacheTtl
                    && goalFieldEnabled == p.goalFieldEnabled
                    && goalFieldPartialEnabled == p.goalFieldPartialEnabled
                    && asyncPathfinding == p.asyncPathfinding
                    && distanceLod == p.distanceLod
                    && goalFieldSlots == p.goalFieldSlots
                    && goalFieldMaxNodes == p.goalFieldMaxNodes
                    && crammingEnabled == p.crammingEnabled
                    && crammingNative == p.crammingNative
                    && entityQueryCache == p.entityQueryCache
                    && entityQueryCandidates == p.entityQueryCandidates
                    && colliderSkip == p.colliderSkip
                    && sensingCache == p.sensingCache
                    && fluidCheckSkip == p.fluidCheckSkip
                    && supportingBlockFastPath == p.supportingBlockFastPath
                    && itemMergeFastPath == p.itemMergeFastPath
                    && cubeCollisionFastPath == p.cubeCollisionFastPath
                    && fastExplosions == p.fastExplosions
                    && galeOptimizations == p.galeOptimizations
                    && dabEnabled == p.dabEnabled
                    && dabStartDistance == p.dabStartDistance
                    && dabMaxTickFreq == p.dabMaxTickFreq
                    && logMonitors == p.logMonitors
                    && lithiumCompat.equalsIgnoreCase(p.lithiumCompat)) {
                    return p;
                }
            }
            return NephritisPreset.CUSTOM;
        }

        void commitAndSave() {
            if (NephritisConfig.isLoaded()) {
                NephritisConfig.PATHFINDING_ENABLED.set(pathfindingEnabled);
                NephritisConfig.PATHFINDING_WEIGHT.set(pathfindingWeight);
                NephritisConfig.PATHFINDING_SMOOTH.set(pathfindingSmooth);
                NephritisConfig.PATHFINDING_CACHE.set(pathfindingCache);
                NephritisConfig.PATHFINDING_CACHE_TTL.set(pathfindingCacheTtl);
                NephritisConfig.GOAL_FIELD_ENABLED.set(goalFieldEnabled);
                NephritisConfig.GOAL_FIELD_PARTIAL.set(goalFieldPartialEnabled);
                NephritisConfig.ASYNC_PATHFINDING.set(asyncPathfinding);
                NephritisConfig.DISTANCE_LOD.set(distanceLod);
                NephritisConfig.GOAL_FIELD_SLOTS.set(goalFieldSlots);
                NephritisConfig.GOAL_FIELD_MAX_NODES.set(goalFieldMaxNodes);
                NephritisConfig.CRAMMING_ENABLED.set(crammingEnabled);
                NephritisConfig.CRAMMING_NATIVE.set(crammingNative);
                NephritisConfig.ENTITY_QUERY_CACHE.set(entityQueryCache);
                NephritisConfig.ENTITY_QUERY_CANDIDATES.set(entityQueryCandidates);
                NephritisConfig.COLLIDER_SKIP.set(colliderSkip);
                NephritisConfig.SENSING_CACHE.set(sensingCache);
                NephritisConfig.FLUID_CHECK_SKIP.set(fluidCheckSkip);
                NephritisConfig.SUPPORTING_BLOCK_FAST_PATH.set(supportingBlockFastPath);
                NephritisConfig.ITEM_MERGE_FAST_PATH.set(itemMergeFastPath);
                NephritisConfig.CUBE_COLLISION_FAST_PATH.set(cubeCollisionFastPath);
                NephritisConfig.FAST_EXPLOSIONS.set(fastExplosions);
                NephritisConfig.GALE_OPTIMIZATIONS.set(galeOptimizations);
                NephritisConfig.DAB_ENABLED.set(dabEnabled);
                NephritisConfig.DAB_START_DISTANCE.set(dabStartDistance);
                NephritisConfig.DAB_MAX_TICK_FREQ.set(dabMaxTickFreq);
                NephritisConfig.LOG_MONITORS.set(logMonitors);
                NephritisConfig.LITHIUM_COMPAT.set(lithiumCompat);
                NephritisConfig.PRESET.set(detectPreset());
                NephritisConfig.applyFromConfig(false);
                NephritisConfig.save();
            } else {
                JpsPathEngine.setEnabled(pathfindingEnabled);
                JpsPathEngine.setWeight(pathfindingWeight);
                JpsPathEngine.setSmooth(pathfindingSmooth);
                JpsPathEngine.setCache(pathfindingCache);
                JpsPathEngine.setCacheTtl(pathfindingCacheTtl);
                JpsPathEngine.setGoalFieldEnabled(goalFieldEnabled);
                JpsPathEngine.setGoalFieldPartialEnabled(goalFieldPartialEnabled);
                JpsPathEngine.setAsyncPathfinding(asyncPathfinding);
                JpsPathEngine.setDistanceLod(distanceLod);
                JpsPathEngine.setGoalFieldSlots(goalFieldSlots);
                JpsPathEngine.setGoalFieldMaxNodes(goalFieldMaxNodes);
                CrammingDispatcher.setEnabled(crammingEnabled);
                CrammingDispatcher.setNativePreferred(crammingNative);
                EntityQueryIndex.setEnabled(entityQueryCache);
                EntityQueryIndex.setCandidatesEnabled(entityQueryCache && entityQueryCandidates);
                ColliderSkip.setEnabled(colliderSkip);
                SensingCache.setEnabled(sensingCache);
                FluidCheckSkip.setEnabled(fluidCheckSkip);
                SupportingBlockFastPath.setEnabled(supportingBlockFastPath);
                ItemMergeFastPath.setEnabled(itemMergeFastPath);
                CubeCollisionFastPath.setEnabled(cubeCollisionFastPath);
                ExplosionOptimizer.setEnabled(fastExplosions);
                GaleOptimizations.setEnabled(galeOptimizations);
                DynamicAiThrottle.setEnabled(dabEnabled);
                DynamicAiThrottle.setStartDistance(dabStartDistance);
                DynamicAiThrottle.setMaxTickFreq(dabMaxTickFreq);
                MonitorManager.setEnabled(logMonitors);
            }
            JpsPathEngine.setVerify(pathVerify);
            JpsPathEngine.setCompare(pathCompare);
        }
    }
}
