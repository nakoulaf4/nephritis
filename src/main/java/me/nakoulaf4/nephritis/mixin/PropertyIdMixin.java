package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.PropertyIdAccess;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicInteger;

@Mixin(Property.class)
public abstract class PropertyIdMixin implements PropertyIdAccess {
    @Unique
    private static final AtomicInteger NEPHRITIS_NEXT_PROP_ID = new AtomicInteger(0);

    @Unique
    private int nephritis$propId;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void nephritis$assignPropId(CallbackInfo ci) {
        this.nephritis$propId = NEPHRITIS_NEXT_PROP_ID.getAndIncrement();
    }

    @Override
    public int nephritis$propId() {
        return this.nephritis$propId;
    }
}
