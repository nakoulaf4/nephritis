package me.nakoulaf4.nephritis.explosion;

import me.nakoulaf4.nephritis.mixin.explosion.BlockBehaviourAccessor;
import me.nakoulaf4.nephritis.world.SectionBlockMeta;
import me.nakoulaf4.nephritis.world.SectionVersionStamp;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

public final class ExplosionColliderMap {
    static final int H = 10, N = 2 * H + 1, S = N + 1;
    private static final int THRESHOLD = 8;

    private static Level level;
    private static double cx, cy, cz;
    private static int epoch = Integer.MIN_VALUE, calls;
    private static long time = Long.MIN_VALUE;
    private static boolean built;
    private static SectionVersionStamp sectionStamp;
    private static int bx, by, bz;
    private static final int[] SAT = new int[S * S * S];
    private static final byte[] CELL = new byte[N * N * N];

    private static final ConcurrentHashMap<BlockState, Boolean> FREE = new ConcurrentHashMap<>();
    private static final Class<?>[] PARAMS = { BlockState.class, BlockGetter.class, BlockPos.class, CollisionContext.class };
    private static final String COLLISION_NAME = collisionShapeMethodName();
    private static final ClassValue<Boolean> OVERRIDES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> c) {
            for (Class<?> k = c; k != null && k != BlockBehaviour.class; k = k.getSuperclass()) {
                for (Method m : k.getDeclaredMethods()) {
                    if (m.getName().equals(COLLISION_NAME) && Arrays.equals(m.getParameterTypes(), PARAMS)) return true;
                }
            }
            return false;
        }
    };
    private static volatile Boolean enabled;

    private ExplosionColliderMap() {}

    private static String collisionShapeMethodName() {
        //? if forge {
        return "m_5939_";
        //? } else if fabric && <26.1 {
        /*return net.fabricmc.loader.api.FabricLoader.getInstance().getMappingResolver().mapMethodName(
            "intermediary",
            "net.minecraft.class_4970",
            "method_9549",
            "(Lnet/minecraft/class_2680;Lnet/minecraft/class_1922;Lnet/minecraft/class_2338;Lnet/minecraft/class_3726;)Lnet/minecraft/class_265;"
        );
        *///? } else {
        /*return "getCollisionShape";
        *///? }
    }

    public static boolean enabled() {
        Boolean cached = enabled;
        if (cached == null) {
            boolean nameOk = false;
            for (Method m : BlockBehaviour.class.getDeclaredMethods()) {
                if (m.getName().equals(COLLISION_NAME) && Arrays.equals(m.getParameterTypes(), PARAMS)) {
                    nameOk = true;
                    break;
                }
            }
            cached = nameOk && ExplosionMixinProbe.airHitSkipAllowed() && ExplosionMixinProbe.clean("colliderMap", LiquidBlock.class);
            enabled = cached;
            LoggerFactory.getLogger("NephritisExplosion").debug(
                "ExplosionColliderMap enabled = {} (getCollisionShape runtime name {} found = {})",
                cached, COLLISION_NAME, nameOk
            );
        }
        return cached;
    }

    public static boolean applies(Entity e) {
        Class<?> c = e.getClass();
        return (c == PrimedTnt.class || c == ItemEntity.class)
            && ExplosionOptimizer.colliderMap
            && ExplosionOptimizer.isServerThread(e.level())
            && enabled();
    }

    public static boolean isFreeState(BlockState st) {
        return free(st);
    }

    static boolean free(BlockState st) {
        Boolean f = FREE.get(st);
        if (f == null) {
            Block b = st.getBlock();
            if (!OVERRIDES.get(b.getClass())) {
                f = !((BlockBehaviourAccessor) b).nephritis$hasCollision();
            } else {
                f = b.getClass() == LiquidBlock.class;
            }
            FREE.put(st, f);
        }
        return f;
    }

    public static int query(Level lvl, Vec3 c, int x0, int y0, int z0, int x1, int y1, int z1) {
        if (!(lvl instanceof ServerLevel sl) || !ExplosionOptimizer.isServerThread(lvl)) return -1;
        long t = ServerTickClock.gameTime(lvl);
        int curEpoch = ExplosionSeenCache.blockEpoch();
        if (lvl != level || c.x != cx || c.y != cy || c.z != cz || time != t) {
            level = lvl;
            cx = c.x;
            cy = c.y;
            cz = c.z;
            epoch = curEpoch;
            time = t;
            calls = 0;
            built = false;
            sectionStamp = null;
        } else if (epoch != curEpoch) {
            if (built && sectionStamp != null && sectionStamp.matches(lvl)) {
                epoch = curEpoch;
            } else {
                epoch = curEpoch;
                calls = 0;
                built = false;
                sectionStamp = null;
            }
        }
        if (!built) {
            if (++calls < THRESHOLD) return -1;
            build(sl, c);
            built = true;
        }
        int ax = x0 - bx, ay = y0 - by, az = z0 - bz, ex = x1 - bx, ey = y1 - by, ez = z1 - bz;
        if (ax < 0 || ay < 0 || az < 0 || ex >= N || ey >= N || ez >= N) return -1;
        int sum = at(ex + 1, ey + 1, ez + 1) - at(ax, ey + 1, ez + 1) - at(ex + 1, ay, ez + 1) - at(ex + 1, ey + 1, az)
            + at(ax, ay, ez + 1) + at(ax, ey + 1, az) + at(ex + 1, ay, az) - at(ax, ay, az);
        ExplosionStats.seenMapQueries++;
        return sum == 0 ? 1 : 0;
    }

    public static boolean readyFor(Level lvl, Vec3 c) {
        if (!built || !ExplosionOptimizer.isServerThread(lvl) || lvl != level
            || c.x != cx || c.y != cy || c.z != cz || time != ServerTickClock.gameTime(lvl)) {
            return false;
        }
        int curEpoch = ExplosionSeenCache.blockEpoch();
        if (epoch == curEpoch) return true;
        if (sectionStamp != null && sectionStamp.matches(lvl)) {
            epoch = curEpoch;
            return true;
        }
        return false;
    }

    public static int cell(int x, int y, int z) {
        int ix = x - bx, iy = y - by, iz = z - bz;
        if (ix < 0 || iy < 0 || iz < 0 || ix >= N || iy >= N || iz >= N) return -1;
        return CELL[(ix * N + iy) * N + iz];
    }

    public static void clearCache() {
        level = null;
        built = false;
        calls = 0;
        epoch = Integer.MIN_VALUE;
        time = Long.MIN_VALUE;
        sectionStamp = null;
    }

    private static int at(int x, int y, int z) {
        return SAT[(x * S + y) * S + z];
    }

    private static void build(ServerLevel l, Vec3 c) {
        ExplosionStats.seenMapBuilds++;
        bx = Mth.floor(c.x) - H;
        by = Mth.floor(c.y) - H;
        bz = Mth.floor(c.z) - H;
        sectionStamp = SectionVersionStamp.capture(l, bx, by, bz, bx + N - 1, by + N - 1, bz + N - 1);
        int minY = ExplosionOptimizer.minY(l), maxY = ExplosionOptimizer.maxYExclusive(l);
        Arrays.fill(SAT, 0);
        for (int ix = 0; ix < N; ix++) {
            int wx = bx + ix;
            for (int iz = 0; iz < N; iz++) {
                int wz = bz + iz;
                LevelChunk ch = l.getChunkSource().getChunkNow(wx >> 4, wz >> 4);
                LevelChunkSection[] secs = ch == null ? null : ch.getSections();
                int lastSy = Integer.MIN_VALUE;
                boolean mixed = false;
                LevelChunkSection sec = null;
                for (int iy = 0; iy < N; iy++) {
                    int wy = by + iy;
                    int v;
                    if (wy < minY || wy >= maxY) {
                        v = 0;
                    } else if (ch == null) {
                        v = 1;
                    } else {
                        int sy = wy >> 4;
                        if (sy != lastSy) {
                            lastSy = sy;
                            sec = secs[ch.getSectionIndexFromSectionY(sy)];
                            mixed = SectionBlockMeta.sectionHasExplosionCollider(sec);
                        }
                        v = !mixed ? 0 : (free(sec.getBlockState(wx & 15, wy & 15, wz & 15)) ? 0 : 1);
                    }
                    SAT[((ix + 1) * S + (iy + 1)) * S + (iz + 1)] = v;
                    CELL[(ix * N + iy) * N + iz] = (byte) v;
                }
            }
        }
        for (int x = 1; x < S; x++) {
            for (int y = 1; y < S; y++) {
                for (int z = 1; z < S; z++) {
                    SAT[(x * S + y) * S + z] += at(x - 1, y, z) + at(x, y - 1, z) + at(x, y, z - 1)
                        - at(x - 1, y - 1, z) - at(x - 1, y, z - 1) - at(x, y - 1, z - 1) + at(x - 1, y - 1, z - 1);
                }
            }
        }
    }
}
