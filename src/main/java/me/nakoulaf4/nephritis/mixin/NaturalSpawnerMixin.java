package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Arrays;
import java.util.function.Consumer;

@Mixin(value = NaturalSpawner.class, priority = 900)
public abstract class NaturalSpawnerMixin {
    @Unique
    private static final ThreadLocal<NephritisSpawnChunkCache> NEPHRITIS_CHUNK_CACHE =
        ThreadLocal.withInitial(NephritisSpawnChunkCache::new);

    @Unique
    private static final class NephritisSpawnChunkCache implements NaturalSpawner.ChunkGetter, Consumer<LevelChunk> {
        private static final int SIZE = 64;
        private static final int MASK = SIZE - 1;
        private final long[] keys = new long[SIZE];
        private final int[] gens = new int[SIZE];
        private final LevelChunk[] chunks = new LevelChunk[SIZE];
        private int gen = 1;
        private NaturalSpawner.ChunkGetter delegate;
        private int pendingSlot;
        private Consumer<LevelChunk> pendingConsumer;

        NephritisSpawnChunkCache reset(NaturalSpawner.ChunkGetter delegate) {
            this.delegate = delegate;
            if (++this.gen == 0) {
                Arrays.fill(this.gens, 0);
                this.gen = 1;
            }
            return this;
        }

        @Override
        public void accept(LevelChunk chunk) {
            this.chunks[this.pendingSlot] = chunk;
            Consumer<LevelChunk> c = this.pendingConsumer;
            if (c != null) c.accept(chunk);
        }

        @Override
        public void query(long chunkPos, Consumer<LevelChunk> consumer) {
            int x = (int) chunkPos;
            int z = (int) (chunkPos >>> 32);
            int slot = ((x * 31) ^ z) & MASK;
            if (this.gens[slot] == this.gen && this.keys[slot] == chunkPos) {
                LevelChunk cached = this.chunks[slot];
                if (cached != null) {
                    consumer.accept(cached);
                }
                return;
            }
            this.gens[slot] = this.gen;
            this.keys[slot] = chunkPos;
            this.chunks[slot] = null;
            this.pendingSlot = slot;
            this.pendingConsumer = consumer;
            try {
                this.delegate.query(chunkPos, this);
            } finally {
                this.pendingConsumer = null;
            }
        }
    }

    @ModifyVariable(
        method = "createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;",
        at = @At("HEAD"),
        argsOnly = true,
        ordinal = 0
    )
    private static NaturalSpawner.ChunkGetter nephritis$cacheChunkGetter(NaturalSpawner.ChunkGetter chunkGetter) {
        return NEPHRITIS_CHUNK_CACHE.get().reset(chunkGetter);
    }
}
