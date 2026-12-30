package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.AttributeIdAccess;
import me.nakoulaf4.nephritis.entity.FastAttributeInstanceMap;
//? if >=1.21.1 {
/*import net.minecraft.core.Holder;
*///? }
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.function.Function;

@Mixin(AttributeMap.class)
public abstract class AttributeMapFastMixin {
    @Mutable
    @Shadow
    @Final
    private Map<Object, AttributeInstance> attributes;

    @Shadow
    @Final
    private AttributeSupplier supplier;

    @Inject(
        method = "<init>(Lnet/minecraft/world/entity/ai/attributes/AttributeSupplier;)V",
        at = @At("TAIL")
    )
    private void nephritis$installFastAttrMap(AttributeSupplier supplier, CallbackInfo ci) {
        Map<Object, AttributeInstance> old = this.attributes;
        FastAttributeInstanceMap<Object, AttributeInstance> fast = new FastAttributeInstanceMap<>();
        if (old != null && !old.isEmpty()) {
            fast.putAll(old);
        }
        this.attributes = fast;
    }

    @Redirect(
        method = "getInstance",
        at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
        require = 0
    )
    private Object nephritis$fastGetInstance(Map<Object, AttributeInstance> map, Object key, Function<Object, AttributeInstance> fn) {
        if (map instanceof FastAttributeInstanceMap<Object, AttributeInstance> fast) {
            AttributeInstance existing = fast.get(key);
            if (existing != null) return existing;
            if (!((AttributeIdAccess.SupplierFastValueAccess) this.supplier).nephritis$hasFastAttribute(key)) {
                return null;
            }
        }
        return map.computeIfAbsent(key, fn);
    }

    //? if >=1.21.1 {
    /*@Redirect(
        method = "getValue(Lnet/minecraft/core/Holder;)D",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/attributes/AttributeSupplier;getValue(Lnet/minecraft/core/Holder;)D"),
        require = 0
    )
    private double nephritis$fastSupplierGetValue(AttributeSupplier supplier, Holder<Attribute> attr) {
        double v = ((AttributeIdAccess.SupplierFastValueAccess) supplier).nephritis$getFastValue(attr);
        return Double.isNaN(v) ? supplier.getValue(attr) : v;
    }

    @Redirect(
        method = "getBaseValue(Lnet/minecraft/core/Holder;)D",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/attributes/AttributeSupplier;getBaseValue(Lnet/minecraft/core/Holder;)D"),
        require = 0
    )
    private double nephritis$fastSupplierGetBaseValue(AttributeSupplier supplier, Holder<Attribute> attr) {
        double v = ((AttributeIdAccess.SupplierFastValueAccess) supplier).nephritis$getFastBaseValue(attr);
        return Double.isNaN(v) ? supplier.getBaseValue(attr) : v;
    }
    *///? } else {
    @Redirect(
        method = "getValue(Lnet/minecraft/world/entity/ai/attributes/Attribute;)D",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/attributes/AttributeSupplier;getValue(Lnet/minecraft/world/entity/ai/attributes/Attribute;)D"),
        require = 0
    )
    private double nephritis$fastSupplierGetValue1201(AttributeSupplier supplier, Attribute attr) {
        double v = ((AttributeIdAccess.SupplierFastValueAccess) supplier).nephritis$getFastValue(attr);
        return Double.isNaN(v) ? supplier.getValue(attr) : v;
    }
    //? }
}
