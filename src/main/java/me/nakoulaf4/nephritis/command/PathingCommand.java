package me.nakoulaf4.nephritis.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import me.nakoulaf4.nephritis.pathfinding.JpsPathEngine;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

final class PathingCommand {
    private PathingCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("pathfinding")
            .then(Commands.literal("on").executes(ctx -> enabled(ctx.getSource(), true)))
            .then(Commands.literal("off").executes(ctx -> enabled(ctx.getSource(), false)))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
            .then(Commands.literal("reset").executes(ctx -> reset(ctx.getSource())))
            .then(Commands.literal("smooth")
                .then(Commands.literal("on").executes(ctx -> smooth(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> smooth(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))))
            .then(Commands.literal("verify")
                .then(Commands.literal("on").executes(ctx -> verify(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> verify(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))))
            .then(Commands.literal("compare")
                .then(Commands.literal("on").executes(ctx -> compare(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> compare(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))))
            .then(Commands.literal("cache")
                .then(Commands.literal("on").executes(ctx -> cache(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> cache(ctx.getSource(), false)))
                .then(Commands.literal("clear").executes(ctx -> clearCache(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))))
            .then(Commands.literal("sessions")
                .then(Commands.literal("auto").executes(ctx -> sessions(ctx.getSource(), "auto")))
                .then(Commands.literal("on").executes(ctx -> sessions(ctx.getSource(), "on")))
                .then(Commands.literal("off").executes(ctx -> sessions(ctx.getSource(), "off")))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))))
            .then(Commands.literal("weight")
                .then(Commands.argument("value", DoubleArgumentType.doubleArg(1.0, 3.0))
                    .executes(ctx -> weight(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "value")))))
            .then(Commands.literal("goalfield")
                .then(Commands.literal("on").executes(ctx -> goalField(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> goalField(ctx.getSource(), false)))
                .then(Commands.literal("partial")
                    .then(Commands.literal("on").executes(ctx -> goalFieldPartial(ctx.getSource(), true)))
                    .then(Commands.literal("off").executes(ctx -> goalFieldPartial(ctx.getSource(), false))))
                .then(Commands.literal("slots")
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 32))
                        .executes(ctx -> goalFieldSlots(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("maxnodes")
                    .then(Commands.argument("count", IntegerArgumentType.integer(256, 8192))
                        .executes(ctx -> goalFieldMaxNodes(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("status").executes(ctx -> goalFieldStatus(ctx.getSource()))))
            .then(Commands.literal("async")
                .then(Commands.literal("on").executes(ctx -> asyncMode(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> asyncMode(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> goalFieldStatus(ctx.getSource()))))
            .then(Commands.literal("lod")
                .then(Commands.literal("on").executes(ctx -> lodMode(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> lodMode(ctx.getSource(), false)))
                .then(Commands.literal("status").executes(ctx -> goalFieldStatus(ctx.getSource()))));
    }

    private static int enabled(CommandSourceStack source, boolean value) {
        JpsPathEngine.setEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding: " + (value ? "ON" : "OFF (vanilla A*)")), true);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding: " + JpsPathEngine.status()), false);
        for (String line : JpsPathEngine.detailLines()) {
            source.sendSuccess(() -> Component.literal("Nephritis pathfinding " + line), false);
        }
        return JpsPathEngine.isEnabled() ? 1 : 0;
    }

    private static int reset(CommandSourceStack source) {
        JpsPathEngine.reset();
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding reset: sessions dropped, counters cleared, engine "
            + (JpsPathEngine.isEnabled() ? "ON" : "OFF")), true);
        return 1;
    }

    private static int smooth(CommandSourceStack source, boolean value) {
        JpsPathEngine.setSmooth(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding smoothing: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int verify(CommandSourceStack source, boolean value) {
        JpsPathEngine.setVerify(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding verify: " + (value ? "ON (every path is checked against vanilla getNeighbors, a mismatch falls back to vanilla)" : "OFF")), true);
        return 1;
    }

    private static int compare(CommandSourceStack source, boolean value) {
        JpsPathEngine.setCompare(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding compare: "
            + (value ? "ON (vanilla A* runs next to the engine, expect extra cost while it is on)" : "OFF")), true);
        return 1;
    }

    private static int cache(CommandSourceStack source, boolean value) {
        JpsPathEngine.setCache(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding shared cell cache: "
            + (value ? "ON (one-off requests of mobs of one kind reuse each other's classified cells)"
                     : "OFF (every request classifies its cells afresh, like vanilla)")), true);
        return 1;
    }

    private static int clearCache(CommandSourceStack source) {
        JpsPathEngine.clearCache();
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding shared cell cache cleared"), true);
        return 1;
    }

    private static int sessions(CommandSourceStack source, String mode) {
        JpsPathEngine.setSessions(mode);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding retained sessions: " + JpsPathEngine.getSessions()
            + (JpsPathEngine.sessionsActive() ? " (in use: a navigation that asks again soon repairs its search tree)"
                                              : " (not in use: with the shared cell cache every request is a single search)")), true);
        return 1;
    }

    private static int weight(CommandSourceStack source, double value) {
        JpsPathEngine.setWeight(value);
        double actual = JpsPathEngine.getWeight();
        source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
            "Nephritis pathfinding heuristic weight: %.2f (1.5 = vanilla-like, 1.0 = optimal paths, slower)", actual)), true);
        return 1;
    }

    private static int goalField(CommandSourceStack source, boolean value) {
        JpsPathEngine.setGoalFieldEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding GoalField: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int goalFieldPartial(CommandSourceStack source, boolean value) {
        JpsPathEngine.setGoalFieldPartialEnabled(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding partial GoalField: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int goalFieldSlots(CommandSourceStack source, int count) {
        JpsPathEngine.setGoalFieldSlots(count);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding GoalField slots/kind: " + JpsPathEngine.getGoalFieldSlots()), true);
        return 1;
    }

    private static int goalFieldMaxNodes(CommandSourceStack source, int count) {
        JpsPathEngine.setGoalFieldMaxNodes(count);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding GoalField maxNodes: " + JpsPathEngine.getGoalFieldMaxNodes()), true);
        return 1;
    }

    private static int asyncMode(CommandSourceStack source, boolean value) {
        JpsPathEngine.setAsyncPathfinding(value);
        source.sendSuccess(() -> Component.literal("Nephritis async GoalField worker: "
            + (value ? "ON (with automatic synchronous fallback)" : "OFF (synchronous only)")), true);
        return 1;
    }

    private static int lodMode(CommandSourceStack source, boolean value) {
        JpsPathEngine.setDistanceLod(value);
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding distance LOD: " + (value ? "ON" : "OFF")), true);
        return 1;
    }

    private static int goalFieldStatus(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Nephritis pathfinding GoalField: "
            + (JpsPathEngine.isGoalFieldEnabled() ? "ON" : "OFF")
            + ", partial=" + (JpsPathEngine.isGoalFieldPartialEnabled() ? "ON" : "OFF")
            + ", async=" + (JpsPathEngine.isAsyncPathfinding() ? "ON" : "OFF")
            + ", distanceLod=" + (JpsPathEngine.isDistanceLod() ? "ON" : "OFF")
            + ", slots=" + JpsPathEngine.getGoalFieldSlots()
            + ", maxNodes=" + JpsPathEngine.getGoalFieldMaxNodes()), false);
        return JpsPathEngine.isGoalFieldEnabled() ? 1 : 0;
    }
}
