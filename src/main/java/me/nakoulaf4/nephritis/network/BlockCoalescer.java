package me.nakoulaf4.nephritis.network;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Coalesces consecutive massive real-world block updates (such as large TNT
 * explosions) within the same chunk into a single full chunk packet when the
 * count exceeds the configured threshold.
 *
 * Adapted under GPL-3.0 from Pulse-MC/Pulse (PulseBuffer.java), modified to
 * preserve strict packet ordering by draining immediately before any non-block
 * packet and skipping mismatched/virtual block updates.
 */
public final class BlockCoalescer {
    public interface SectionAccess {
        net.minecraft.core.SectionPos nephritis$sectionPos();
        short[] nephritis$positions();
        BlockState[] nephritis$states();
    }

    public interface Owner {
        void nephritis$drainCoalescedBlocks();
    }

    private final int threshold;
    private final Long2ObjectLinkedOpenHashMap<List<Packet<?>>> byChunk = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2IntOpenHashMap counts = new Long2IntOpenHashMap();
    private boolean draining;

    public BlockCoalescer(int threshold) {
        this.threshold = threshold;
        this.counts.defaultReturnValue(0);
    }

    public boolean isEmpty() {
        return byChunk.isEmpty();
    }

    public boolean isDraining() {
        return draining;
    }

    private static long packChunk(int cx, int cz) {
        return ((long) cx & 0xFFFFFFFFL) | (((long) cz & 0xFFFFFFFFL) << 32);
    }

    /**
     * Try to buffer a block-update packet. Returns true if buffered, false if it
     * should be sent immediately (after draining any prior buffered blocks).
     */
    public boolean offer(ServerPlayer player, Packet<?> packet) {
        if (draining || player == null || !(player.level() instanceof ServerLevel level)) return false;
        long chunkKey;
        int changeCount;
        if (packet instanceof ClientboundBlockUpdatePacket p) {
            BlockPos pos = p.getPos();
            if (!level.isLoaded(pos) || !p.getBlockState().equals(level.getBlockState(pos))) {
                return false;
            }
            chunkKey = packChunk(pos.getX() >> 4, pos.getZ() >> 4);
            changeCount = 1;
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket p && p instanceof SectionAccess access) {
            short[] positions = access.nephritis$positions();
            BlockState[] states = access.nephritis$states();
            if (positions == null || positions.length == 0 || states == null || states.length != positions.length) {
                return false;
            }
            var sec = access.nephritis$sectionPos();
            BlockPos firstPos = sec.relativeToBlockPos(positions[0]);
            if (!level.isLoaded(firstPos) || !states[0].equals(level.getBlockState(firstPos))) {
                return false;
            }
            chunkKey = packChunk(sec.x(), sec.z());
            changeCount = positions.length;
        } else {
            return false;
        }
        List<Packet<?>> list = byChunk.get(chunkKey);
        if (list == null) {
            list = new ArrayList<>(8);
            byChunk.put(chunkKey, list);
        }
        list.add(packet);
        counts.addTo(chunkKey, changeCount);
        return true;
    }

    /** Drain all buffered block packets in chunk insertion order, substituting full chunk packets over threshold. */
    public void drain(ServerPlayer player, Consumer<Packet<?>> sender) {
        if (draining || byChunk.isEmpty()) return;
        draining = true;
        try {
            ServerLevel level = player != null && player.level() instanceof ServerLevel sl ? sl : null;
            for (var entry : byChunk.long2ObjectEntrySet()) {
                long chunkKey = entry.getLongKey();
                List<Packet<?>> packets = entry.getValue();
                int total = counts.get(chunkKey);
                if (level != null && total >= threshold) {
                    int cx = (int) chunkKey;
                    int cz = (int) (chunkKey >> 32);
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk != null) {
                        NetworkMetrics.recordBlocksCoalesced(total);
                        sender.accept(new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null));
                        continue;
                    }
                }
                for (int i = 0; i < packets.size(); i++) {
                    sender.accept(packets.get(i));
                }
            }
        } finally {
            byChunk.clear();
            counts.clear();
            draining = false;
        }
    }
}
