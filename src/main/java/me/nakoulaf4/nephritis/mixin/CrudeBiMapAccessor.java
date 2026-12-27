package me.nakoulaf4.nephritis.mixin;

import net.minecraft.util.CrudeIncrementalIntIdentityHashBiMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CrudeIncrementalIntIdentityHashBiMap.class)
public interface CrudeBiMapAccessor<K> {
    @Accessor("byId") K[] nephritis$byId();
}
