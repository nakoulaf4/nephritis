package me.nakoulaf4.nephritis.pathfinding;

import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;

public final class PathingEvents {
    private PathingEvents() {}

    public static void onChunkChanged(LevelAccessor accessor, ChunkAccess chunk) {
        if (accessor instanceof Level level && !level.isClientSide()) {
            //? if >=26.1 {
            /*((ChangeLogHolder) level).nephritis$pathChangeLog().chunk(chunk.getPos().x(), chunk.getPos().z());
            *///? } else {
            ((ChangeLogHolder) level).nephritis$pathChangeLog().chunk(chunk.getPos().x, chunk.getPos().z);
            //? }
        }
    }

    public static void onServerStopped() {
        JpsPathEngine.release();
    }
}
