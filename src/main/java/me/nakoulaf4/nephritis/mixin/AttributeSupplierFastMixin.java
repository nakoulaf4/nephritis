package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.AttributeIdAccess;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;
import java.util.Map;

@Mixin(AttributeSupplier.class)
public abstract class AttributeSupplierFastMixin implements AttributeIdAccess.SupplierFastValueAccess {
    @Shadow @Final private Map<?, AttributeInstance> instances;

    @Unique private Object[] nephritis$fastKeys;
    @Unique private AttributeInstance[] nephritis$fastVals;
    @Unique private double[] nephritis$fastValues;
    @Unique private double[] nephritis$fastBaseValues;
    @Unique private boolean nephritis$hasNonIdKey;

    @Inject(method = "<init>(Ljava/util/Map;)V", at = @At("TAIL"))
    private void nephritis$buildFastTable(Map<?, AttributeInstance> map, CallbackInfo ci) {
        Object[] fk = new Object[AttributeIdAccess.FAST_CAPACITY];
        AttributeInstance[] fv = new AttributeInstance[AttributeIdAccess.FAST_CAPACITY];
        double[] fval = new double[AttributeIdAccess.FAST_CAPACITY];
        double[] fbase = new double[AttributeIdAccess.FAST_CAPACITY];
        Arrays.fill(fval, Double.NaN);
        Arrays.fill(fbase, Double.NaN);
        boolean nonId = false;
        if (this.instances != null) {
            for (Map.Entry<?, AttributeInstance> e : this.instances.entrySet()) {
                Object k = e.getKey();
                AttributeInstance inst = e.getValue();
                int id = AttributeIdAccess.idOf(k);
                if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY && fk[id] == null) {
                    fk[id] = k;
                    fv[id] = inst;
                    if (inst != null) {
                        fval[id] = inst.getValue();
                        fbase[id] = inst.getBaseValue();
                    }
                } else {
                    nonId = true;
                }
            }
        }
        this.nephritis$fastKeys = fk;
        this.nephritis$fastVals = fv;
        this.nephritis$fastValues = fval;
        this.nephritis$fastBaseValues = fbase;
        this.nephritis$hasNonIdKey = nonId;
    }

    @Override
    public double nephritis$getFastValue(Object key) {
        Object[] fk = this.nephritis$fastKeys;
        if (fk != null) {
            int id = AttributeIdAccess.idOf(key);
            if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY && fk[id] == key) {
                return this.nephritis$fastValues[id];
            }
        }
        return Double.NaN;
    }

    @Override
    public double nephritis$getFastBaseValue(Object key) {
        Object[] fk = this.nephritis$fastKeys;
        if (fk != null) {
            int id = AttributeIdAccess.idOf(key);
            if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY && fk[id] == key) {
                return this.nephritis$fastBaseValues[id];
            }
        }
        return Double.NaN;
    }

    @Override
    public boolean nephritis$hasFastAttribute(Object key) {
        Object[] fk = this.nephritis$fastKeys;
        if (fk != null) {
            int id = AttributeIdAccess.idOf(key);
            if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY) {
                Object stored = fk[id];
                if (stored == key) {
                    return true;
                }
                if (stored == null && !this.nephritis$hasNonIdKey) {
                    return false;
                }
            }
        }
        return this.instances.containsKey(key);
    }

    @Redirect(
        method = "getAttributeInstance",
        at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"),
        require = 0
    )
    private Object nephritis$fastSupplierGet(Map<?, ?> map, Object key) {
        Object[] fk = this.nephritis$fastKeys;
        if (fk != null) {
            int id = AttributeIdAccess.idOf(key);
            if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY) {
                Object stored = fk[id];
                if (stored == key) {
                    return this.nephritis$fastVals[id];
                }
                if (stored == null && !this.nephritis$hasNonIdKey) {
                    return null;
                }
            }
        }
        return map.get(key);
    }

    @Redirect(
        method = "hasAttribute",
        at = @At(value = "INVOKE", target = "Ljava/util/Map;containsKey(Ljava/lang/Object;)Z"),
        require = 0
    )
    private boolean nephritis$fastSupplierContains(Map<?, ?> map, Object key) {
        Object[] fk = this.nephritis$fastKeys;
        if (fk != null) {
            int id = AttributeIdAccess.idOf(key);
            if (id >= 0 && id < AttributeIdAccess.FAST_CAPACITY) {
                Object stored = fk[id];
                if (stored == key) {
                    return true;
                }
                if (stored == null && !this.nephritis$hasNonIdKey) {
                    return false;
                }
            }
        }
        return map.containsKey(key);
    }
}
