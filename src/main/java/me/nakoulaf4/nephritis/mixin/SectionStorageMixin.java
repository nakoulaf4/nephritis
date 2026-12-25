package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.PoiColumnCacheBridge;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(value = SectionStorage.class, priority = 900)
public abstract class SectionStorageMixin<R> implements PoiColumnCacheBridge {
    @Shadow @Final protected LevelHeightAccessor levelHeightAccessor;
    @Shadow protected abstract Optional<R> getOrLoad(long sectionKey);

    @Override
    public Optional<?> nephritis$getOrLoadSection(long sectionKey) {
        return this.getOrLoad(sectionKey);
    }

    @Override
    public LevelHeightAccessor nephritis$heightAccessor() {
        return this.levelHeightAccessor;
    }

    @Override
    public void nephritis$invalidatePoiColumn(long sectionKey) {
        // Overridden in PoiManagerMixin
    }

    @Inject(method = "getOrCreate(J)Ljava/lang/Object;", at = @At("HEAD"))
    private void nephritis$onGetOrCreate(long sectionKey, CallbackInfoReturnable<R> cir) {
        this.nephritis$invalidatePoiColumn(sectionKey);
    }

    //? if >=1.21.1 {
    /*@Inject(method = "remove(J)V", at = @At("HEAD"))
    private void nephritis$onRemove(long sectionKey, CallbackInfo ci) {
        this.nephritis$invalidatePoiColumn(sectionKey);
    }
    *///? }
}
