package me.nakoulaf4.nephritis.entity;

import net.minecraft.world.entity.ai.attributes.Attribute;
//? if >=1.21.1 {
/*import net.minecraft.core.Holder;
*///? }

import java.util.concurrent.atomic.AtomicInteger;

public interface AttributeIdAccess {
    AtomicInteger NEXT_ID = new AtomicInteger(0);
    int FAST_CAPACITY = 64;

    interface HolderAttrIdAccess {
        int nephritis$getHolderAttrId();
    }

    interface SupplierFastValueAccess {
        double nephritis$getFastValue(Object key);
        double nephritis$getFastBaseValue(Object key);
    }

    int nephritis$attrId();

    static int idOf(Object key) {
        if (key == null) return -1;
        //? if >=1.21.1 {
        /*if (key.getClass() == Holder.Reference.class) {
            return ((HolderAttrIdAccess) key).nephritis$getHolderAttrId();
        }
        *///? }
        if (key instanceof Attribute a) {
            return ((AttributeIdAccess) a).nephritis$attrId();
        }
        //? if >=1.21.1 {
        /*if (key instanceof Holder<?> h && h.isBound() && h.value() instanceof Attribute a) {
            return ((AttributeIdAccess) a).nephritis$attrId();
        }
        *///? }
        return -1;
    }
}
