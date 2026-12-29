package me.nakoulaf4.nephritis.pathfinding;

import me.nakoulaf4.nephritis.mixin.PathNavigationRegionAccessor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
//? if >=1.21.1 {
/*import net.minecraft.world.level.pathfinder.PathType;
*///? }
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

public final class PathTypeFastAccess {
    public interface BlockStatePathTypeAccess {
        byte nephritis$getCachedPathType(int epoch);
        void nephritis$setCachedPathType(int epoch, byte value);
    }

    public interface SectionPathMetaAccess {
        byte nephritis$getHazardState();
        byte nephritis$getOverhangState();
        int nephritis$getWriteVersion();
        byte nephritis$getInsideEffectState();
        byte nephritis$getFireLavaState();
        byte nephritis$getColliderState();
        byte nephritis$getClimbableState();
        byte nephritis$getUnitSpeedState();
        int nephritis$getNonAirYMask();
        long[] nephritis$getNonAirBits();
    }

    public static final byte HAZARD_UNKNOWN = 0;
    public static final byte HAZARD_CLEAN = 1;
    public static final byte HAZARD_PRESENT = 2;

    public static final byte OVERHANG_UNKNOWN = 0;
    public static final byte OVERHANG_NONE = 1;
    public static final byte OVERHANG_UPWARD_ONLY = 2;
    public static final byte OVERHANG_GENERAL = 3;

    //? if >=1.21.1 {
    /*public static final PathType[] PATH_TYPES = PathType.values();
    private static final ThreadLocal<BlockState> PENDING_STATE = new ThreadLocal<>();
    *///? }

    private static final AtomicInteger TAG_EPOCH = new AtomicInteger(1);

    private static final ClassValue<Boolean> VANILLA_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    public static final Predicate<BlockState> HAS_NEIGHBOR_MODIFIER = PathTypeFastAccess::isNeighborModifierBlock;
    public static final Predicate<BlockState> HAS_ANY_OVERHANG =
        state -> state.hasLargeCollisionShape() || state.is(Blocks.MOVING_PISTON);
    public static final Predicate<BlockState> HAS_GENERAL_OVERHANG = PathTypeFastAccess::isGeneralOverhangBlock;

    private PathTypeFastAccess() {}

    public static int tagEpoch() {
        return TAG_EPOCH.get();
    }

    public static void invalidate() {
        int next = TAG_EPOCH.incrementAndGet();
        if (next == 0) {
            TAG_EPOCH.compareAndSet(0, 1);
        }
    }

    public static boolean isVanillaClass(Class<?> cls) {
        return VANILLA_CLASS.get(cls);
    }

    public static boolean isNeighborModifierBlock(BlockState state) {
        if (state == null || state.isAir()) return false;
        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) return true;
        Block block = state.getBlock();
        if (!VANILLA_CLASS.get(block.getClass())) return true;
        if (WalkNodeEvaluator.isBurningBlock(state)) return true;
        return state.is(Blocks.CACTUS)
            || state.is(Blocks.SWEET_BERRY_BUSH)
            || state.is(Blocks.WITHER_ROSE)
            || state.is(Blocks.POINTED_DRIPSTONE);
    }

    public static boolean isGeneralOverhangBlock(BlockState state) {
        if (state == null || state.isAir()) return false;
        if (state.is(Blocks.MOVING_PISTON)) return true;
        if (!state.hasLargeCollisionShape()) return false;
        Class<?> cls = state.getBlock().getClass();
        return cls != FenceBlock.class && cls != WallBlock.class && cls != FenceGateBlock.class;
    }

    //? if >=1.21.1 {
    /*public static boolean isVanillaStaticPathBlock(BlockState state) {
        if (state == null) return false;
        if (!VANILLA_CLASS.get(state.getBlock().getClass())) return false;
        FluidState fluid = state.getFluidState();
        return fluid.isEmpty() || VANILLA_CLASS.get(fluid.getType().getClass());
    }

    public static void setPendingState(BlockState state) {
        PENDING_STATE.set(state);
    }

    public static BlockState takePendingState() {
        BlockState s = PENDING_STATE.get();
        if (s != null) {
            PENDING_STATE.set(null);
        }
        return s;
    }
    *///? }

    public static boolean areaHasNoNeighborModifiers(BlockGetter getter, int x, int y, int z) {
        if (getter instanceof PathNavigationRegionAccessor nav) {
            int cx0 = (x - 1) >> 4;
            int cx1 = (x + 1) >> 4;
            int cz0 = (z - 1) >> 4;
            int cz1 = (z + 1) >> 4;
            int sy0 = getter.getSectionIndex(y - 1);
            int sy1 = getter.getSectionIndex(y + 1);
            ChunkAccess[][] chunks = nav.nephritis$chunks();
            int baseX = nav.nephritis$centerX();
            int baseZ = nav.nephritis$centerZ();
            if (cx0 == cx1 && cz0 == cz1 && sy0 == sy1) {
                return sectionClean(chunks, baseX, baseZ, cx0, cz0, sy0);
            }
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int cz = cz0; cz <= cz1; cz++) {
                    int ix = cx - baseX;
                    int iz = cz - baseZ;
                    if (ix < 0 || ix >= chunks.length) return false;
                    ChunkAccess[] col = chunks[ix];
                    if (col == null || iz < 0 || iz >= col.length) return false;
                    ChunkAccess chunk = col[iz];
                    if (chunk == null) return false;
                    LevelChunkSection[] sections = chunk.getSections();
                    for (int sy = sy0; sy <= sy1; sy++) {
                        if (sy < 0 || sy >= sections.length) continue;
                        LevelChunkSection sec = sections[sy];
                        if (sec != null && !sec.hasOnlyAir()) {
                            if (!(sec instanceof SectionPathMetaAccess meta) || meta.nephritis$getHazardState() != HAZARD_CLEAN) {
                                return false;
                            }
                        }
                    }
                }
            }
            return true;
        }
        if (getter instanceof Level level) {
            int cx0 = (x - 1) >> 4;
            int cx1 = (x + 1) >> 4;
            int cz0 = (z - 1) >> 4;
            int cz1 = (z + 1) >> 4;
            int sy0 = level.getSectionIndex(y - 1);
            int sy1 = level.getSectionIndex(y + 1);
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int cz = cz0; cz <= cz1; cz++) {
                    ChunkAccess chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) return false;
                    LevelChunkSection[] sections = chunk.getSections();
                    for (int sy = sy0; sy <= sy1; sy++) {
                        if (sy < 0 || sy >= sections.length) continue;
                        LevelChunkSection sec = sections[sy];
                        if (sec != null && !sec.hasOnlyAir()) {
                            if (!(sec instanceof SectionPathMetaAccess meta) || meta.nephritis$getHazardState() != HAZARD_CLEAN) {
                                return false;
                            }
                        }
                    }
                }
            }
            return true;
        }
        return false;
    }

    private static boolean sectionClean(ChunkAccess[][] chunks, int baseX, int baseZ, int cx, int cz, int sy) {
        int ix = cx - baseX;
        int iz = cz - baseZ;
        if (ix < 0 || ix >= chunks.length) return false;
        ChunkAccess[] col = chunks[ix];
        if (col == null || iz < 0 || iz >= col.length) return false;
        ChunkAccess chunk = col[iz];
        if (chunk == null) return false;
        LevelChunkSection[] sections = chunk.getSections();
        if (sy < 0 || sy >= sections.length) return true;
        LevelChunkSection sec = sections[sy];
        if (sec == null || sec.hasOnlyAir()) return true;
        return sec instanceof SectionPathMetaAccess meta && meta.nephritis$getHazardState() == HAZARD_CLEAN;
    }
}
