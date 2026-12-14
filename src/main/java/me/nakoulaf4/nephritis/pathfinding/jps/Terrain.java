package me.nakoulaf4.nephritis.pathfinding.jps;

public interface Terrain {
    int BLOCKED = -1;
    int OPEN = 0;

    int FLAG_NO_DIAGONAL = 1;

    int FLAG_DESCEND = 2;

    int FLAG_NO_STEP_UP = 4;

    int cell(int x, int y, int z);

    double malus(int cls);

    default int flags(int cls) {
        return 0;
    }

    default byte[] floors() {
        return null;
    }

    int FLOOR_HIGH = 8;

    default int blockedFloor16(int x, int y, int z) {
        return 0;
    }

    default boolean needsHeadroom(int cls) {
        return false;
    }

    default boolean jumpClear(int x, int y, int z, int floor16) {
        return true;
    }

    default void forgetClasses() {}

    default int minY() {
        return -64;
    }

    default int maxY() {
        return 320;
    }
}
