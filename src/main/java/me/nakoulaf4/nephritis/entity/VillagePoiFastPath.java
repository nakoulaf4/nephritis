package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;

public final class VillagePoiFastPath {
    private static final int SECTION_SEARCH_RADIUS = 48;
    private static final Predicate<Holder<PoiType>> IS_VILLAGE_POI = holder -> holder.is(PoiTypeTags.VILLAGE);

    private static final Map<ServerLevel, LevelCache> CACHES = new IdentityHashMap<>();
    private static volatile ServerLevel lastLevel;
    private static volatile LevelCache lastCache;

    private VillagePoiFastPath() {}

    public static boolean canReachOccupiedVillagePoi(ServerLevel level, BlockPos mobPos) {
        if (level == null || mobPos == null) return true;
        MinecraftServer server = level.getServer();
        if (server == null || !server.isSameThread()) return true;

        LevelCache cache = cacheFor(level);
        long tick = ServerTickClock.gameTime(level);
        if (cache.tick != tick) {
            cache.tick = tick;
            cache.sections.clear();
        }

        long secKey = SectionPos.asLong(mobPos);
        byte state = cache.sections.get(secKey);
        if (state != 0) {
            return state > 0;
        }

        SectionPos section = SectionPos.of(secKey);
        if (level.sectionsToVillage(section) > 6) {
            cache.sections.put(secKey, (byte) -1);
            return false;
        }

        boolean found = level.getPoiManager()
            .getInRange(IS_VILLAGE_POI, section.center(), SECTION_SEARCH_RADIUS, PoiManager.Occupancy.IS_OCCUPIED)
            .findAny()
            .isPresent();
        cache.sections.put(secKey, (byte) (found ? 1 : -1));
        return found;
    }

    public static void onLevelUnload(ServerLevel level) {
        if (level == null) return;
        synchronized (CACHES) {
            CACHES.remove(level);
            if (lastLevel == level) {
                lastLevel = null;
                lastCache = null;
            }
        }
    }

    public static void onServerStopping() {
        synchronized (CACHES) {
            CACHES.clear();
            lastLevel = null;
            lastCache = null;
        }
    }

    private static LevelCache cacheFor(ServerLevel level) {
        if (lastLevel == level) {
            LevelCache cached = lastCache;
            if (cached != null) return cached;
        }
        synchronized (CACHES) {
            LevelCache cache = CACHES.computeIfAbsent(level, ignored -> new LevelCache());
            lastLevel = level;
            lastCache = cache;
            return cache;
        }
    }

    private static final class LevelCache {
        long tick = Long.MIN_VALUE;
        final Long2ByteOpenHashMap sections = new Long2ByteOpenHashMap();
    }
}
