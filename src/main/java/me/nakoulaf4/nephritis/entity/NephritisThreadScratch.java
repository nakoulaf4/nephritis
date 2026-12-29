package me.nakoulaf4.nephritis.entity;

import net.minecraft.core.BlockPos;

public final class NephritisThreadScratch {
    private static volatile Thread serverThread;
    private static final NephritisThreadScratch SERVER = new NephritisThreadScratch();
    private static final ThreadLocal<NephritisThreadScratch> FALLBACK =
        ThreadLocal.withInitial(NephritisThreadScratch::new);

    public final BlockPos.MutableBlockPos mposSupport = new BlockPos.MutableBlockPos();
    public final BlockPos.MutableBlockPos mposLos = new BlockPos.MutableBlockPos();
    public final BlockPos.MutableBlockPos mposWall = new BlockPos.MutableBlockPos();
    final CubeCollisionFastPath.Scratch cube = new CubeCollisionFastPath.Scratch();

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
}
