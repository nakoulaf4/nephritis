package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.AttributeIdAccess;
import net.minecraft.world.entity.ai.attributes.Attribute;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Attribute.class)
public abstract class AttributeIdMixin implements AttributeIdAccess {
    @Unique
    private final int nephritis$attrId = AttributeIdAccess.NEXT_ID.getAndIncrement();

    @Override
    public int nephritis$attrId() {
        return this.nephritis$attrId;
    }
}
