package me.nakoulaf4.nephritis.world;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Set;
import java.util.function.Predicate;

public final class HeightmapFastAccess {
    public interface Access {
        Predicate<BlockState> nephritis$isOpaque();
        void nephritis$setHeight(int x, int z, int y);
    }

    private HeightmapFastAccess() {}

    public static void primeHeightmapsFast(ChunkAccess chunk, Set<Heightmap.Types> types) {
        int count = types.size();
        if (count == 0) return;

        Heightmap[] maps = new Heightmap[count];
        @SuppressWarnings("unchecked")
        Predicate<BlockState>[] preds = new Predicate[count];
        long[][] remaining = new long[count][4];
        int[] unresolved = new int[count];
        int idx = 0;
        for (Heightmap.Types t : types) {
            Heightmap hm = chunk.getOrCreateHeightmapUnprimed(t);
            maps[idx] = hm;
            preds[idx] = ((Access) hm).nephritis$isOpaque();
            remaining[idx][0] = -1L;
            remaining[idx][1] = -1L;
            remaining[idx][2] = -1L;
            remaining[idx][3] = -1L;
            unresolved[idx] = 256;
            idx++;
        }

        LevelChunkSection[] sections = chunk.getSections();
        int topSection = sections.length - 1;
        while (topSection >= 0 && (sections[topSection] == null || sections[topSection].hasOnlyAir())) {
            topSection--;
        }
        if (topSection < 0) return;

        int activeCount = count;
        int[] secMaps = new int[count];
        for (int sIdx = topSection; sIdx >= 0 && activeCount > 0; sIdx--) {
            LevelChunkSection section = sections[sIdx];
            if (section == null || section.hasOnlyAir()) continue;
            int matched = 0;
            for (int m = 0; m < count; m++) {
                if (unresolved[m] > 0 && section.maybeHas(preds[m])) {
                    secMaps[matched++] = m;
                }
            }
            if (matched == 0) continue;

            int secBaseY = chunk.getSectionYFromSectionIndex(sIdx) << 4;
            for (int ly = 15; ly >= 0 && matched > 0; ly--) {
                int wy = secBaseY + ly;
                long u0 = 0L, u1 = 0L, u2 = 0L, u3 = 0L;
                for (int mi = 0; mi < matched; mi++) {
                    long[] rm = remaining[secMaps[mi]];
                    u0 |= rm[0];
                    u1 |= rm[1];
                    u2 |= rm[2];
                    u3 |= rm[3];
                }
                if ((u0 | u1 | u2 | u3) == 0L) break;

                for (int word = 0; word < 4; word++) {
                    long bits = word == 0 ? u0 : word == 1 ? u1 : word == 2 ? u2 : u3;
                    while (bits != 0L) {
                        int bitIdx = Long.numberOfTrailingZeros(bits);
                        long bit = 1L << bitIdx;
                        bits ^= bit;
                        int col = (word << 6) | bitIdx;
                        int x = col & 15;
                        int z = col >>> 4;
                        BlockState state = section.getBlockState(x, ly, z);
                        for (int mi = 0; mi < matched; ) {
                            int m = secMaps[mi];
                            if ((remaining[m][word] & bit) != 0L && preds[m].test(state)) {
                                ((Access) maps[m]).nephritis$setHeight(x, z, wy + 1);
                                remaining[m][word] ^= bit;
                                if (--unresolved[m] == 0) {
                                    activeCount--;
                                    secMaps[mi] = secMaps[--matched];
                                    continue;
                                }
                            }
                            mi++;
                        }
                    }
                }
            }
        }
    }

    public static int scanDownward(ChunkAccess chunk, Predicate<BlockState> isOpaque, int x, int startY, int z, int minY) {
        LevelChunkSection[] sections = chunk.getSections();
        int sIdx = chunk.getSectionIndex(startY);
        int minSIdx = Math.max(0, chunk.getSectionIndex(minY));
        if (sIdx >= sections.length) sIdx = sections.length - 1;
        for (; sIdx >= minSIdx; sIdx--) {
            LevelChunkSection sec = sections[sIdx];
            if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(isOpaque)) continue;
            int secBaseY = chunk.getSectionYFromSectionIndex(sIdx) << 4;
            int topLy = Math.min(15, startY - secBaseY);
            int botLy = Math.max(0, minY - secBaseY);
            for (int ly = topLy; ly >= botLy; ly--) {
                if (isOpaque.test(sec.getBlockState(x, ly, z))) {
                    return secBaseY + ly + 1;
                }
            }
        }
        return minY;
    }
}
