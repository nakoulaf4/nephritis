package me.nakoulaf4.nephritis.world;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

public final class ServerTickClock {
    private static volatile Level currentLevel;
    private static volatile Thread serverThread;
    private static long currentGameTime;

    private ServerTickClock() {}

    public static void beginTick(ServerLevel level) {
        serverThread = Thread.currentThread();
        currentGameTime = level.getGameTime();
        currentLevel = level;
    }

    public static void refreshTick(ServerLevel level) {
        if (level == currentLevel && Thread.currentThread() == serverThread) {
            currentGameTime = level.getGameTime();
        }
    }

    public static void endTick(ServerLevel level) {
        if (level == currentLevel) {
            currentLevel = null;
        }
    }

    public static boolean isCurrentServerLevel(Level level) {
        return level == currentLevel && Thread.currentThread() == serverThread;
    }

    public static long currentGameTimeUnsafe() {
        return currentGameTime;
    }

    public static long gameTime(Level level) {
        if (level == currentLevel && Thread.currentThread() == serverThread) {
            return currentGameTime;
        }
        return level.getGameTime();
    }
}
