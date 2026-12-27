package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.SectionSpatialGrid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Entity.class, priority = 900)
public abstract class EntityBoundsSyncMixin implements SectionSpatialGrid.EntityGridHandle {
    @Unique
    private SectionSpatialGrid nephritis$secGrid;

    @Unique
    private int nephritis$secSlot = -1;

    @Override
    public SectionSpatialGrid nephritis$getSectionGrid() {
        return this.nephritis$secGrid;
    }

    @Override
    public void nephritis$setSectionGrid(SectionSpatialGrid grid) {
        this.nephritis$secGrid = grid;
    }

    @Override
    public int nephritis$getSectionSlot() {
        return this.nephritis$secSlot;
    }

    @Override
    public void nephritis$setSectionSlot(int slot) {
        this.nephritis$secSlot = slot;
    }

    @Inject(method = "setBoundingBox(Lnet/minecraft/world/phys/AABB;)V", at = @At("TAIL"))
    private void nephritis$syncSectionGridBounds(AABB box, CallbackInfo ci) {
        SectionSpatialGrid grid = this.nephritis$secGrid;
        if (grid != null) {
            grid.onBoundsChanged(this.nephritis$secSlot, box);
        }
    }
}
