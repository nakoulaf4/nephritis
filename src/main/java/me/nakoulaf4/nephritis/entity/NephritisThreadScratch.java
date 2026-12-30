package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.Arrays;

public final class NephritisThreadScratch {
    private static volatile Thread serverThread;
    private static final NephritisThreadScratch SERVER = new NephritisThreadScratch();
    private static final ThreadLocal<NephritisThreadScratch> FALLBACK =
        ThreadLocal.withInitial(NephritisThreadScratch::new);

    private static final int CHUNK_CACHE_SIZE = 64;
    private static final int CHUNK_CACHE_MASK = CHUNK_CACHE_SIZE - 1;

    public final BlockPos.MutableBlockPos mposSupport = new BlockPos.MutableBlockPos();
    public final BlockPos.MutableBlockPos mposLos = new BlockPos.MutableBlockPos();
    public final BlockPos.MutableBlockPos mposWall = new BlockPos.MutableBlockPos();
    public final ArrayList<Entity> collidableScratch = new ArrayList<>(16);
    final CubeCollisionFastPath.Scratch cube = new CubeCollisionFastPath.Scratch();

    private Level chunkLevel;
    private long chunkTick = Long.MIN_VALUE;
    private int chunkGen = 1;
    private final int[] chunkX = new int[CHUNK_CACHE_SIZE];
    private final int[] chunkZ = new int[CHUNK_CACHE_SIZE];
    private final int[] chunkSlotGen = new int[CHUNK_CACHE_SIZE];
    private final LevelChunk[] chunkRef = new LevelChunk[CHUNK_CACHE_SIZE];

    private NephritisThreadScratch() {}

    public static NephritisThreadScratch get() {
        Thread cur = Thread.currentThread();
        Thread srv = serverThread;
        if (cur == srv) return SERVER;
        if ((srv == null || !srv.isAlive()) && "Server thread".equals(cur.getName())) {
            serverThread = cur;
            return SERVER;
        }
        return FALLBACK.get();
    }

    public LevelChunk getTickChunk(Level level, int cx, int cz) {
        long now = ServerTickClock.gameTime(level);
        if (this.chunkTick != now || this.chunkLevel != level) {
            this.chunkLevel = level;
            this.chunkTick = now;
            if (++this.chunkGen == 0) {
                Arrays.fill(this.chunkSlotGen, 0);
                this.chunkGen = 1;
            }
        }
        int slot = ((cx * 31) ^ cz) & CHUNK_CACHE_MASK;
        if (this.chunkSlotGen[slot] == this.chunkGen && this.chunkX[slot] == cx && this.chunkZ[slot] == cz) {
            return this.chunkRef[slot];
        }
        LevelChunk c = level.getChunkSource().getChunkNow(cx, cz);
        if (c != null) {
            this.chunkSlotGen[slot] = this.chunkGen;
            this.chunkX[slot] = cx;
            this.chunkZ[slot] = cz;
            this.chunkRef[slot] = c;
        }
        return c;
    }
}
