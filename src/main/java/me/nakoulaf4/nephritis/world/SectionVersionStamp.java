package me.nakoulaf4.nephritis.world;

import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

public final class SectionVersionStamp {
    private static final int MAX_SECTIONS = 128;

    private final int cx0, cx1, sy0, sy1, cz0, cz1;
    private final int[] versions;

    private SectionVersionStamp(int cx0, int cx1, int sy0, int sy1, int cz0, int cz1, int[] versions) {
        this.cx0 = cx0;
        this.cx1 = cx1;
        this.sy0 = sy0;
        this.sy1 = sy1;
        this.cz0 = cz0;
        this.cz1 = cz1;
        this.versions = versions;
    }

    public static int singleSectionVersion(Level level, int cx, int sectionIndex, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) return -1;
        LevelChunkSection[] secs = chunk.getSections();
        if (sectionIndex < 0 || sectionIndex >= secs.length) return 0;
        LevelChunkSection sec = secs[sectionIndex];
        if (sec == null) return 0;
        return sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta ? meta.nephritis$getWriteVersion() : -1;
    }

    public static SectionVersionStamp capture(Level level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int cx0 = minX >> 4;
        int cx1 = maxX >> 4;
        int cz0 = minZ >> 4;
        int cz1 = maxZ >> 4;
        int sy0 = level.getSectionIndex(minY);
        int sy1 = level.getSectionIndex(maxY);
        int nx = cx1 - cx0 + 1;
        int ny = sy1 - sy0 + 1;
        int nz = cz1 - cz0 + 1;
        long total = (long) nx * ny * nz;
        if (total <= 0L || total > MAX_SECTIONS) return null;
        int[] vers = new int[(int) total];
        int k = 0;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return null;
                LevelChunkSection[] secs = chunk.getSections();
                for (int sy = sy0; sy <= sy1; sy++) {
                    if (sy < 0 || sy >= secs.length) {
                        vers[k++] = 0;
                    } else {
                        LevelChunkSection sec = secs[sy];
                        if (sec == null) {
                            vers[k++] = 0;
                        } else if (sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
                            vers[k++] = meta.nephritis$getWriteVersion();
                        } else {
                            return null;
                        }
                    }
                }
            }
        }
        return new SectionVersionStamp(cx0, cx1, sy0, sy1, cz0, cz1, vers);
    }

    public boolean matches(Level level) {
        int k = 0;
        int[] vers = this.versions;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return false;
                LevelChunkSection[] secs = chunk.getSections();
                for (int sy = sy0; sy <= sy1; sy++) {
                    int cur;
                    if (sy < 0 || sy >= secs.length) {
                        cur = 0;
                    } else {
                        LevelChunkSection sec = secs[sy];
                        if (sec == null) {
                            cur = 0;
                        } else if (sec instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
                            cur = meta.nephritis$getWriteVersion();
                        } else {
                            return false;
                        }
                    }
                    if (cur != vers[k++]) return false;
                }
            }
        }
        return true;
    }
}
