package me.nakoulaf4.nephritis.mixin.network;

import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;

//? if <1.21 {
// 1.20.1 does not have PlayerChunkSender. Excluded by NephritisMixinPlugin on 1.20.1.
@Mixin(Connection.class)
public abstract class PlayerChunkSenderMixin {}
//? } elif >=26.1 {
/*import me.nakoulaf4.nephritis.network.BitsetEntityTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerChunkSender.class)
public abstract class PlayerChunkSenderMixin {
    @Inject(method = "sendChunk", at = @At("RETURN"), require = 0)
    private static void nephritis$onChunkSent(ServerGamePacketListenerImpl listener, ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
        if (level.getChunkSource().chunkMap instanceof BitsetEntityTracker.ChunkMapBridge bridge) {
            ChunkPos pos = chunk.getPos();
            bridge.nephritis$onChunkSent(listener.player, pos.x(), pos.z());
        }
    }

    @Inject(method = "dropChunk", at = @At("RETURN"), require = 0)
    private void nephritis$onChunkDropped(ServerPlayer player, ChunkPos pos, CallbackInfo ci) {
        if (player.level() instanceof ServerLevel sl && sl.getChunkSource().chunkMap instanceof BitsetEntityTracker.ChunkMapBridge bridge) {
            bridge.nephritis$onChunkDropped(player, pos.x(), pos.z());
        }
    }
}
*///? } else {
/*import me.nakoulaf4.nephritis.network.BitsetEntityTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerChunkSender.class)
public abstract class PlayerChunkSenderMixin {
    @Inject(method = "sendChunk", at = @At("RETURN"), require = 0)
    private static void nephritis$onChunkSent(ServerGamePacketListenerImpl listener, ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
        if (level.getChunkSource().chunkMap instanceof BitsetEntityTracker.ChunkMapBridge bridge) {
            ChunkPos pos = chunk.getPos();
            bridge.nephritis$onChunkSent(listener.player, pos.x, pos.z);
        }
    }

    @Inject(method = "dropChunk", at = @At("RETURN"), require = 0)
    private void nephritis$onChunkDropped(ServerPlayer player, ChunkPos pos, CallbackInfo ci) {
        if (player.level() instanceof ServerLevel sl && sl.getChunkSource().chunkMap instanceof BitsetEntityTracker.ChunkMapBridge bridge) {
            bridge.nephritis$onChunkDropped(player, pos.x, pos.z);
        }
    }
}
*///? }
