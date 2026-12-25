package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = ServerChunkCache.class, priority = 900)
public abstract class ServerChunkCacheSpawnMixin {
    @Shadow @Final ServerLevel level;

    //? if >=1.21.5 {
    /*@ModifyArg(
        method = "tickChunks(Lnet/minecraft/util/profiling/ProfilerFiller;J)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/NaturalSpawner;createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;"
        ),
        index = 1,
        require = 0
    )
    *///? } else if >=1.21.4 {
    /*@ModifyArg(
        method = "tickChunks(Lnet/minecraft/util/profiling/ProfilerFiller;JLjava/util/List;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/NaturalSpawner;createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;"
        ),
        index = 1,
        require = 0
    )
    *///? } else {
    @ModifyArg(
        method = "tickChunks()V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/NaturalSpawner;createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;"
        ),
        index = 1,
        require = 0
    )
    //? }
    private Iterable<Entity> nephritis$denseSpawnEntities(Iterable<Entity> original) {
        Iterable<Entity> fast = EntityQueryIndex.getSpawnCountableEntities(this.level);
        return fast != null ? fast : original;
    }
}
