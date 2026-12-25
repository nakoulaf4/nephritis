package me.nakoulaf4.nephritis.entity;

import net.minecraft.world.level.LevelHeightAccessor;

import java.util.Optional;

public interface PoiColumnCacheBridge {
    Optional<?> nephritis$getOrLoadSection(long sectionKey);
    LevelHeightAccessor nephritis$heightAccessor();
    void nephritis$invalidatePoiColumn(long sectionKey);
}
