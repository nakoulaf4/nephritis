package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = NaturalSpawner.class, priority = 900)
public abstract class NaturalSpawnerMixin {
    @ModifyVariable(
        method = "createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;",
        at = @At("HEAD"),
        argsOnly = true,
        ordinal = 0
    )
    private static NaturalSpawner.ChunkGetter nephritis$cacheChunkGetter(NaturalSpawner.ChunkGetter chunkGetter) {
        final long[] keys = {
            Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE,
            Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE,
            Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE,
            Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE
        };
        final LevelChunk[] chunks = new LevelChunk[16];
        return (chunkPos, consumer) -> {
            int slot = ((int) chunkPos & 3) | (((int) (chunkPos >>> 32) & 3) << 2);
            if (keys[slot] == chunkPos) {
                LevelChunk cached = chunks[slot];
                if (cached != null) {
                    consumer.accept(cached);
                }
                return;
            }
            keys[slot] = chunkPos;
            chunks[slot] = null;
            chunkGetter.query(chunkPos, chunk -> {
                chunks[slot] = chunk;
                consumer.accept(chunk);
            });
        };
    }
}
