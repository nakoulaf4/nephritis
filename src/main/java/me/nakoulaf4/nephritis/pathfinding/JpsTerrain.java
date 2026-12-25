package me.nakoulaf4.nephritis.pathfinding;

import java.util.Arrays;
import me.nakoulaf4.nephritis.pathfinding.jps.Terrain;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21.1 {
/*import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
*///? } else {
import net.minecraft.world.level.pathfinder.BlockPathTypes;
//? }
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;

final class JpsTerrain implements Terrain {
    //? if >=1.21.1 {
    /*static final PathType[] TYPES = PathType.values();
    static final int PLAIN = 1 + PathType.WALKABLE.ordinal();
    static final int WALKABLE_ORD = PathType.WALKABLE.ordinal();
    private static final int DOOR = PathType.WALKABLE_DOOR.ordinal();
    private static final int HONEY = PathType.STICKY_HONEY.ordinal();
    private static final int WALKABLE = PathType.WALKABLE.ordinal();
    private static final int WATER_ORD = PathType.WATER.ordinal();
    private static final int FENCE_ORD = PathType.FENCE.ordinal();
    private static final int DOOR_WOOD_ORD = PathType.DOOR_WOOD_CLOSED.ordinal();
    private static final int DOOR_IRON_ORD = PathType.DOOR_IRON_CLOSED.ordinal();
    *///? } else {
    static final BlockPathTypes[] TYPES = BlockPathTypes.values();
    static final int PLAIN = 1 + BlockPathTypes.WALKABLE.ordinal();
    static final int WALKABLE_ORD = BlockPathTypes.WALKABLE.ordinal();
    private static final int DOOR = BlockPathTypes.WALKABLE_DOOR.ordinal();
    private static final int HONEY = BlockPathTypes.STICKY_HONEY.ordinal();
    private static final int WALKABLE = BlockPathTypes.WALKABLE.ordinal();
    private static final int WATER_ORD = BlockPathTypes.WATER.ordinal();
    private static final int FENCE_ORD = BlockPathTypes.FENCE.ordinal();
    private static final int DOOR_WOOD_ORD = BlockPathTypes.DOOR_WOOD_CLOSED.ordinal();
    private static final int DOOR_IRON_ORD = BlockPathTypes.DOOR_IRON_CLOSED.ordinal();
    //? }
    private static final int DEEP = TYPES.length;
    private static final int BASE_BITS = 5;
    private static final int BASE_MASK = (1 << BASE_BITS) - 1;
    static final int VARIANTS = 8;
    private static final Overflow OVERFLOW = new Overflow();

    static final class Overflow extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Overflow() {
            super("more than " + VARIANTS + " kinds of floor for one path type", null, false, false);
        }
    }

    private final int minY;
    private final int maxY;
    private final double[] malus = new double[TYPES.length + 1];
    private final byte[] floors = new byte[256];
    private final byte[] variantFloor = new byte[(BASE_MASK + 1) * VARIANTS];
    private final int[] variants = new int[BASE_MASK + 1];
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private WalkNodeEvaluator evaluator;
    private PathNavigationRegion view;
    private Mob mob;
    //? if >=1.21.1 {
    /*private PathfindingContext context;
    *///? }
    private boolean floats;
    private boolean overFences;
    private boolean narrow;
    private boolean wide;

    JpsTerrain(int minY, int maxY) {
        this.minY = minY;
        this.maxY = maxY;
        resetClasses();
    }

    void resetClasses() {
        Arrays.fill(floors, (byte) 0);
        Arrays.fill(variantFloor, (byte) 0);
        Arrays.fill(variants, 1);
    }

    @Override
    public void forgetClasses() {
        resetClasses();
    }

    private int classOf(int base, int offset) {
        int n = variants[base];
        for (int v = 0; v < n; v++) {
            if (variantFloor[base * VARIANTS + v] == offset) return v << BASE_BITS | base;
        }
        if (n == VARIANTS) throw OVERFLOW;
        variantFloor[base * VARIANTS + n] = (byte) offset;
        variants[base] = n + 1;
        int id = n << BASE_BITS | base;
        floors[id] = (byte) offset;
        return id;
    }

    static long scan(WalkNodeEvaluator evaluator, PathNavigationRegion view, Mob mob, double[] table) {
        BlockPos at = mob.blockPosition();
        boolean onRail = view.getBlockState(at).getBlock() instanceof BaseRailBlock
            || view.getBlockState(at.below()).getBlock() instanceof BaseRailBlock;
        return scanCommon(evaluator, mob, table, onRail);
    }

    static long scanLevel(WalkNodeEvaluator evaluator, Level level, BlockPos at, BlockState atState, Mob mob, double[] table) {
        boolean onRail = atState.getBlock() instanceof BaseRailBlock
            || level.getBlockState(at.below()).getBlock() instanceof BaseRailBlock;
        return scanCommon(evaluator, mob, table, onRail);
    }

    private static long scanCommon(WalkNodeEvaluator evaluator, Mob mob, double[] table, boolean onRail) {
        long fp = 17;
        for (int i = 0; i < TYPES.length; i++) {
            double m = mob.getPathfindingMalus(TYPES[i]);
            table[i] = m;
            fp = fp * 31 + Double.doubleToLongBits(m);
        }
        fp = fp * 31 + (evaluator.canPassDoors() ? 1 : 0) + (evaluator.canOpenDoors() ? 2 : 0)
            + (evaluator.canFloat() ? 4 : 0) + (evaluator.canWalkOverFences() ? 8 : 0);
        fp = fp * 31 + Float.floatToIntBits(mob.getBbWidth());
        fp = fp * 31 + Float.floatToIntBits(mob.getBbHeight());
        fp = fp * 31 + Float.floatToIntBits(mob.maxUpStep());
        fp = fp * 31 + (onRail ? 1 : 0);
        return fp;
    }

    void bind(WalkNodeEvaluator evaluator, PathNavigationRegion view, Mob mob, double[] table) {
        this.evaluator = evaluator;
        this.view = view;
        this.mob = mob;
        //? if >=1.21.1 {
        /*this.context = new PathfindingContext(view, mob);
        *///? }
        System.arraycopy(table, 0, malus, 0, TYPES.length);
        malus[DEEP] = table[WATER_ORD];
        floats = evaluator.canFloat();
        overFences = evaluator.canWalkOverFences();
        narrow = mob.getBbWidth() < 1.0F;
        wide = !narrow;
    }

    void unbind() {
        evaluator = null;
        view = null;
        mob = null;
        //? if >=1.21.1 {
        /*context = null;
        *///? }
    }

    //? if >=1.21.1 {
    /*static boolean partialCollision(PathType type) {
        return type == PathType.FENCE || type == PathType.DOOR_WOOD_CLOSED || type == PathType.DOOR_IRON_CLOSED;
    }

    static PathType typeOf(int code) {
        if (code <= 0) return code == 0 ? PathType.OPEN : PathType.BLOCKED;
        int base = code - 1 & BASE_MASK;
        return base == DEEP ? PathType.WATER : TYPES[base];
    }

    private boolean unclimbable(PathType below) {
        if (malus[below.ordinal()] >= 0) return false;
        return below == PathType.FENCE ? !overFences
            : below == PathType.UNPASSABLE_RAIL || below == PathType.TRAPDOOR
                || below == PathType.POWDER_SNOW;
    }
    *///? } else {
    static boolean partialCollision(BlockPathTypes type) {
        return type == BlockPathTypes.FENCE || type == BlockPathTypes.DOOR_WOOD_CLOSED || type == BlockPathTypes.DOOR_IRON_CLOSED;
    }

    static BlockPathTypes typeOf(int code) {
        if (code <= 0) return code == 0 ? BlockPathTypes.OPEN : BlockPathTypes.BLOCKED;
        int base = code - 1 & BASE_MASK;
        return base == DEEP ? BlockPathTypes.WATER : TYPES[base];
    }

    private boolean unclimbable(BlockPathTypes below) {
        if (malus[below.ordinal()] >= 0) return false;
        return below == BlockPathTypes.FENCE ? !overFences
            : below == BlockPathTypes.UNPASSABLE_RAIL || below == BlockPathTypes.TRAPDOOR
                || below == BlockPathTypes.POWDER_SNOW;
    }
    //? }

    static boolean walksPartialCollision(double[] table) {
        return table[FENCE_ORD] >= 0 || table[DOOR_WOOD_ORD] >= 0 || table[DOOR_IRON_ORD] >= 0;
    }

    boolean isPlain(int code) {
        return code == PLAIN && malus[PLAIN - 1] <= 0.0;
    }

    @Override
    public int cell(int x, int y, int z) {
        //? if >=1.21.1 {
        /*PathType type = evaluator.getPathTypeOfMob(context, x, y, z, mob);
        int ordinal = type.ordinal();
        if (malus[ordinal] < 0) return BLOCKED;
        if (type == PathType.OPEN) return OPEN;
        int base = ordinal;
        if (type == PathType.WATER) {
            if (!floats && evaluator.getPathTypeOfMob(context, x, y - 1, z, mob) == PathType.WATER) base = DEEP;
        } else if (unclimbable(wide ? evaluator.getPathTypeOfMob(context, x, y - 1, z, mob) : evaluator.getPathType(context, x, y - 1, z))) {
            return BLOCKED;
        }
        *///? } else {
        BlockPathTypes type = evaluator.getBlockPathType(view, x, y, z, mob);
        int ordinal = type.ordinal();
        if (malus[ordinal] < 0) return BLOCKED;
        if (type == BlockPathTypes.OPEN) return OPEN;
        int base = ordinal;
        if (type == BlockPathTypes.WATER) {
            if (!floats && evaluator.getBlockPathType(view, x, y - 1, z, mob) == BlockPathTypes.WATER) base = DEEP;
        } else if (unclimbable(wide ? evaluator.getBlockPathType(view, x, y - 1, z, mob) : evaluator.getBlockPathType(view, x, y - 1, z))) {
            return BLOCKED;
        }
        //? }
        return 1 + classOf(base, floorOffset(x, y, z));
    }

    private double floorLevel(int x, int y, int z) {
        probe.set(x, y, z);
        return floats && view.getFluidState(probe).is(FluidTags.WATER) ? (double) y + 0.5D : WalkNodeEvaluator.getFloorLevel(view, probe);
    }

    private int floorOffset(int x, int y, int z) {
        return (int) Math.round((floorLevel(x, y, z) - (double) y) * 16.0D);
    }

    @Override
    public byte[] floors() {
        return floors;
    }

    @Override
    public int blockedFloor16(int x, int y, int z) {
        return floorOffset(x, y, z);
    }

    @Override
    public boolean needsHeadroom(int cls) {
        return narrow && (cls & BASE_MASK) == WALKABLE;
    }

    @Override
    public boolean jumpClear(int x, int y, int z, int floor16) {
        double half = (double) mob.getBbWidth() / 2.0D;
        double cx = (double) x + 0.5D, cz = (double) z + 0.5D;
        double target = (double) y + 1.0D + (double) floor16 / 16.0D;
        AABB box = new AABB(cx - half, floorLevel(x, y + 1, z) + 0.001D, cz - half, cx + half, (double) mob.getBbHeight() + target - 0.002D, cz + half);
        return view.noCollision(mob, box);
    }

    @Override
    public double malus(int cls) {
        return malus[cls & BASE_MASK];
    }

    @Override
    public int flags(int cls) {
        int base = cls & BASE_MASK;
        return base == DOOR ? FLAG_NO_DIAGONAL : base == DEEP ? FLAG_DESCEND : base == HONEY ? FLAG_NO_STEP_UP : 0;
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int maxY() {
        return maxY;
    }
}
