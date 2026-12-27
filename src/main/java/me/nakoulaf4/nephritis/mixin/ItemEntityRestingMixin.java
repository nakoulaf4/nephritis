package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.world.SectionVersionStamp;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = ItemEntity.class, priority = 900)
public abstract class ItemEntityRestingMixin {
    @Unique private double nephritis$ncMinX = Double.NaN;
    @Unique private double nephritis$ncMinY;
    @Unique private double nephritis$ncMinZ;
    @Unique private double nephritis$ncMaxX;
    @Unique private double nephritis$ncMaxY;
    @Unique private double nephritis$ncMaxZ;
    @Unique private int nephritis$ncCx;
    @Unique private int nephritis$ncSy;
    @Unique private int nephritis$ncCz;
    @Unique private int nephritis$ncVer = -1;
    @Unique private boolean nephritis$ncResult;

    @Redirect(
        method = "tick()V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"
        ),
        require = 0
    )
    private boolean nephritis$cachedRestingNoCollision(Level level, Entity entity, AABB box) {
        if (level instanceof ServerLevel sl && box != null) {
            int cx0 = Mth.floor(box.minX) >> 4;
            int cx1 = Mth.floor(box.maxX) >> 4;
            int cz0 = Mth.floor(box.minZ) >> 4;
            int cz1 = Mth.floor(box.maxZ) >> 4;
            int sy0 = sl.getSectionIndex(Mth.floor(box.minY));
            int sy1 = sl.getSectionIndex(Mth.floor(box.maxY));
            if (cx0 == cx1 && cz0 == cz1 && sy0 == sy1) {
                int ver = SectionVersionStamp.singleSectionVersion(sl, cx0, sy0, cz0);
                if (ver > 0
                    && ver == this.nephritis$ncVer
                    && cx0 == this.nephritis$ncCx && sy0 == this.nephritis$ncSy && cz0 == this.nephritis$ncCz
                    && box.minX == this.nephritis$ncMinX && box.minY == this.nephritis$ncMinY && box.minZ == this.nephritis$ncMinZ
                    && box.maxX == this.nephritis$ncMaxX && box.maxY == this.nephritis$ncMaxY && box.maxZ == this.nephritis$ncMaxZ
                    && (EntityQueryIndex.hasNoCollidables(sl) || EntityQueryIndex.isProvablyEmptyForCollision(sl, entity, box))) {
                    return this.nephritis$ncResult;
                }
                boolean res = level.noCollision(entity, box);
                if (ver > 0 && (EntityQueryIndex.hasNoCollidables(sl) || EntityQueryIndex.isProvablyEmptyForCollision(sl, entity, box))) {
                    this.nephritis$ncMinX = box.minX;
                    this.nephritis$ncMinY = box.minY;
                    this.nephritis$ncMinZ = box.minZ;
                    this.nephritis$ncMaxX = box.maxX;
                    this.nephritis$ncMaxY = box.maxY;
                    this.nephritis$ncMaxZ = box.maxZ;
                    this.nephritis$ncCx = cx0;
                    this.nephritis$ncSy = sy0;
                    this.nephritis$ncCz = cz0;
                    this.nephritis$ncVer = ver;
                    this.nephritis$ncResult = res;
                } else {
                    this.nephritis$ncVer = -1;
                }
                return res;
            }
            this.nephritis$ncVer = -1;
        }
        return level.noCollision(entity, box);
    }
}
