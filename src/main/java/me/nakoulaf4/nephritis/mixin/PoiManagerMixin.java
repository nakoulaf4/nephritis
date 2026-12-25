package me.nakoulaf4.nephritis.mixin;

import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.nakoulaf4.nephritis.entity.PoiColumnCacheBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.LevelHeightAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Mixin(value = PoiManager.class, priority = 900)
public abstract class PoiManagerMixin implements PoiColumnCacheBridge {
    @Unique private final LongOpenHashSet nephritis$loadedColumns = new LongOpenHashSet();
    @Unique private final Long2LongOpenHashMap nephritis$columnMasks = new Long2LongOpenHashMap();

    @Unique
    private static long nephritis$colKey(int cx, int cz) {
        return ((long) cx & 0xFFFFFFFFL) | (((long) cz & 0xFFFFFFFFL) << 32);
    }

    @Override
    public void nephritis$invalidatePoiColumn(long sectionKey) {
        long colKey = nephritis$colKey(SectionPos.x(sectionKey), SectionPos.z(sectionKey));
        this.nephritis$loadedColumns.remove(colKey);
        this.nephritis$columnMasks.remove(colKey);
    }

    @Inject(method = "onSectionLoad(J)V", at = @At("HEAD"))
    private void nephritis$onPoiSectionLoad(long sectionKey, CallbackInfo ci) {
        this.nephritis$invalidatePoiColumn(sectionKey);
    }

    @Inject(method = "remove(Lnet/minecraft/core/BlockPos;)V", at = @At("TAIL"))
    private void nephritis$onPoiRemove(BlockPos pos, CallbackInfo ci) {
        long colKey = nephritis$colKey(pos.getX() >> 4, pos.getZ() >> 4);
        this.nephritis$loadedColumns.remove(colKey);
        this.nephritis$columnMasks.remove(colKey);
    }

    @Unique
    private int nephritis$minSection(LevelHeightAccessor h) {
        //? if >=1.21.4 {
        /*return h.getMinSectionY();
        *///? } else {
        return h.getMinSection();
        //? }
    }

    @Unique
    private int nephritis$maxSection(LevelHeightAccessor h) {
        //? if >=1.21.4 {
        /*return h.getMaxSectionY() + 1;
        *///? } else {
        return h.getMaxSection();
        //? }
    }

    @Unique
    private long nephritis$columnMask(int cx, int cz, int minSy, int maxSy) {
        long colKey = nephritis$colKey(cx, cz);
        if (this.nephritis$loadedColumns.contains(colKey)) {
            return this.nephritis$columnMasks.get(colKey);
        }
        long mask = 0L;
        for (int sy = minSy; sy < maxSy; sy++) {
            Optional<?> opt = this.nephritis$getOrLoadSection(SectionPos.asLong(cx, sy, cz));
            if (opt.isPresent()) {
                PoiSection section = (PoiSection) opt.get();
                Map<Holder<PoiType>, Set<PoiRecord>> byType = ((PoiSectionAccessor) (Object) section).nephritis$byType();
                if (!byType.isEmpty()) {
                    mask |= 1L << (sy - minSy);
                }
            }
        }
        this.nephritis$loadedColumns.add(colKey);
        if (mask != 0L) {
            this.nephritis$columnMasks.put(colKey, mask);
        } else {
            this.nephritis$columnMasks.remove(colKey);
        }
        return mask;
    }

    @Unique
    private ArrayList<PoiRecord> nephritis$collectSquare(
        Predicate<Holder<PoiType>> typePred,
        BlockPos pos,
        int distance,
        PoiManager.Occupancy occupancy,
        boolean radial
    ) {
        LevelHeightAccessor h = this.nephritis$heightAccessor();
        int minSy = nephritis$minSection(h);
        int maxSy = nephritis$maxSection(h);
        int sectionCount = maxSy - minSy;
        boolean useMask = sectionCount > 0 && sectionCount <= 64;

        int px = pos.getX();
        int pz = pos.getZ();
        int chunkRad = Math.floorDiv(distance, 16) + 1;
        int baseCx = px >> 4;
        int baseCz = pz >> 4;
        int minCx = baseCx - chunkRad;
        int maxCx = baseCx + chunkRad;
        int minCz = baseCz - chunkRad;
        int maxCz = baseCz + chunkRad;
        double maxDistSq = (double) distance * (double) distance;
        Predicate<? super PoiRecord> occTest = occupancy.getTest();
        ArrayList<PoiRecord> out = null;

        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                if (useMask) {
                    long mask = nephritis$columnMask(cx, cz, minSy, maxSy);
                    while (mask != 0L) {
                        int bit = Long.numberOfTrailingZeros(mask);
                        mask &= mask - 1L;
                        Optional<?> opt = this.nephritis$getOrLoadSection(SectionPos.asLong(cx, minSy + bit, cz));
                        if (opt.isEmpty()) continue;
                        out = nephritis$scanSection((PoiSection) opt.get(), typePred, occTest, pos, px, pz, distance, maxDistSq, radial, out);
                    }
                } else {
                    for (int sy = minSy; sy < maxSy; sy++) {
                        Optional<?> opt = this.nephritis$getOrLoadSection(SectionPos.asLong(cx, sy, cz));
                        if (opt.isEmpty()) continue;
                        out = nephritis$scanSection((PoiSection) opt.get(), typePred, occTest, pos, px, pz, distance, maxDistSq, radial, out);
                    }
                }
            }
        }
        return out;
    }

    @Unique
    private static ArrayList<PoiRecord> nephritis$scanSection(
        PoiSection section,
        Predicate<Holder<PoiType>> typePred,
        Predicate<? super PoiRecord> occTest,
        BlockPos center,
        int px, int pz,
        int distance,
        double maxDistSq,
        boolean radial,
        ArrayList<PoiRecord> out
    ) {
        Map<Holder<PoiType>, Set<PoiRecord>> byType = ((PoiSectionAccessor) (Object) section).nephritis$byType();
        if (byType.isEmpty()) return out;
        for (Map.Entry<Holder<PoiType>, Set<PoiRecord>> entry : byType.entrySet()) {
            Set<PoiRecord> set = entry.getValue();
            if (set.isEmpty() || !typePred.test(entry.getKey())) continue;
            for (PoiRecord rec : set) {
                if (!occTest.test(rec)) continue;
                BlockPos rp = rec.getPos();
                if (Math.abs(rp.getX() - px) > distance || Math.abs(rp.getZ() - pz) > distance) continue;
                if (radial && rp.distSqr(center) > maxDistSq) continue;
                if (out == null) out = new ArrayList<>(8);
                out.add(rec);
            }
        }
        return out;
    }

    @Inject(method = "getInSquare", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastGetInSquare(
        Predicate<Holder<PoiType>> typePred,
        BlockPos pos,
        int distance,
        PoiManager.Occupancy occupancy,
        CallbackInfoReturnable<Stream<PoiRecord>> cir
    ) {
        ArrayList<PoiRecord> list = nephritis$collectSquare(typePred, pos, distance, occupancy, false);
        cir.setReturnValue(list == null ? Stream.empty() : list.stream());
    }

    @Inject(method = "getInRange", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastGetInRange(
        Predicate<Holder<PoiType>> typePred,
        BlockPos pos,
        int distance,
        PoiManager.Occupancy occupancy,
        CallbackInfoReturnable<Stream<PoiRecord>> cir
    ) {
        ArrayList<PoiRecord> list = nephritis$collectSquare(typePred, pos, distance, occupancy, true);
        cir.setReturnValue(list == null ? Stream.empty() : list.stream());
    }

    @Inject(method = "findAllWithType", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastFindAllWithType(
        Predicate<Holder<PoiType>> typePred,
        Predicate<BlockPos> posPred,
        BlockPos pos,
        int distance,
        PoiManager.Occupancy occupancy,
        CallbackInfoReturnable<Stream<Pair<Holder<PoiType>, BlockPos>>> cir
    ) {
        ArrayList<PoiRecord> recs = nephritis$collectSquare(typePred, pos, distance, occupancy, true);
        if (recs == null) {
            cir.setReturnValue(Stream.empty());
            return;
        }
        ArrayList<Pair<Holder<PoiType>, BlockPos>> pairs = null;
        for (int i = 0, n = recs.size(); i < n; i++) {
            PoiRecord r = recs.get(i);
            BlockPos rp = r.getPos();
            if (!posPred.test(rp)) continue;
            if (pairs == null) pairs = new ArrayList<>(Math.min(n, 16));
            pairs.add(Pair.of(r.getPoiType(), rp));
        }
        cir.setReturnValue(pairs == null ? Stream.empty() : pairs.stream());
    }

    @Inject(method = "findAllClosestFirstWithType", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastFindAllClosestFirstWithType(
        Predicate<Holder<PoiType>> typePred,
        Predicate<BlockPos> posPred,
        BlockPos pos,
        int distance,
        PoiManager.Occupancy occupancy,
        CallbackInfoReturnable<Stream<Pair<Holder<PoiType>, BlockPos>>> cir
    ) {
        ArrayList<PoiRecord> recs = nephritis$collectSquare(typePred, pos, distance, occupancy, true);
        if (recs == null) {
            cir.setReturnValue(Stream.empty());
            return;
        }
        ArrayList<Pair<Holder<PoiType>, BlockPos>> pairs = null;
        for (int i = 0, n = recs.size(); i < n; i++) {
            PoiRecord r = recs.get(i);
            BlockPos rp = r.getPos();
            if (!posPred.test(rp)) continue;
            if (pairs == null) pairs = new ArrayList<>(Math.min(n, 16));
            pairs.add(Pair.of(r.getPoiType(), rp));
        }
        if (pairs == null) {
            cir.setReturnValue(Stream.empty());
            return;
        }
        if (pairs.size() > 1) {
            pairs.sort(Comparator.comparingDouble(p -> p.getSecond().distSqr(pos)));
        }
        cir.setReturnValue(pairs.stream());
    }
}
