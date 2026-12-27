package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.world.FastStatePropertyLayout;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Optional;

@Mixin(value = StateHolder.class, priority = 900)
public abstract class StateHolderFastMixin<O, S> {
    @Shadow @Final protected O owner;
    //? if >=1.21.1 {
    /*@Shadow @Final private it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap<Property<?>, Comparable<?>> values;
    *///? } else {
    @Shadow @Final private com.google.common.collect.ImmutableMap<Property<?>, Comparable<?>> values;
    //? }
    //? if <1.21.4 {
    @Shadow private com.google.common.collect.Table<Property<?>, Comparable<?>, S> neighbours;
    //? }

    @Unique private FastStatePropertyLayout nephritis$layout;
    @Unique private Object[] nephritis$rawValues;
    //? if <1.21.4 {
    @Unique private volatile Object[][] nephritis$neighbourGrid;
    //? }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void nephritis$initFastProps(CallbackInfo ci) {
        Map<Property<?>, Comparable<?>> vals = this.values;
        if (vals != null && !vals.isEmpty()) {
            FastStatePropertyLayout layout = FastStatePropertyLayout.forOwner(this.owner, vals);
            Object[] extracted = layout.extractValues(vals);
            if (extracted != null) {
                this.nephritis$layout = layout;
                this.nephritis$rawValues = extracted;
            }
        }
    }

    @Inject(
        method = "hasProperty(Lnet/minecraft/world/level/block/state/properties/Property;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private <T extends Comparable<T>> void nephritis$fastHasProperty(Property<T> property, CallbackInfoReturnable<Boolean> cir) {
        FastStatePropertyLayout layout = this.nephritis$layout;
        if (layout != null) {
            cir.setReturnValue(layout.slot(property) >= 0);
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(
        method = "getValue(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;",
        at = @At("HEAD"),
        cancellable = true
    )
    private <T extends Comparable<T>> void nephritis$fastGetValue(Property<T> property, CallbackInfoReturnable<T> cir) {
        FastStatePropertyLayout layout = this.nephritis$layout;
        if (layout != null) {
            int slot = layout.slot(property);
            if (slot >= 0) {
                cir.setReturnValue((T) this.nephritis$rawValues[slot]);
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(
        method = "getOptionalValue(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/util/Optional;",
        at = @At("HEAD"),
        cancellable = true
    )
    private <T extends Comparable<T>> void nephritis$fastGetOptionalValue(Property<T> property, CallbackInfoReturnable<Optional<T>> cir) {
        FastStatePropertyLayout layout = this.nephritis$layout;
        if (layout != null) {
            int slot = layout.slot(property);
            cir.setReturnValue(slot >= 0 ? Optional.of((T) this.nephritis$rawValues[slot]) : Optional.empty());
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(
        method = "setValue(Lnet/minecraft/world/level/block/state/properties/Property;Ljava/lang/Comparable;)Ljava/lang/Object;",
        at = @At("HEAD"),
        cancellable = true
    )
    private <T extends Comparable<T>, V extends T> void nephritis$fastSetValue(
        Property<T> property, V value, CallbackInfoReturnable<S> cir
    ) {
        FastStatePropertyLayout layout = this.nephritis$layout;
        if (layout == null) return;
        int slot = layout.slot(property);
        if (slot < 0) return;
        if (this.nephritis$rawValues[slot] == value) {
            cir.setReturnValue((S) (Object) this);
            return;
        }
        //? if <1.21.4 {
        int valIdx = layout.valueIndex(slot, value);
        if (valIdx >= 0 && this.neighbours != null) {
            Object[][] grid = this.nephritis$neighbourGrid;
            if (grid == null) {
                grid = nephritis$buildNeighbourGrid(layout);
                this.nephritis$neighbourGrid = grid;
            }
            Object[] row = grid[slot];
            if (row != null && valIdx < row.length) {
                Object target = row[valIdx];
                if (target != null) {
                    cir.setReturnValue((S) target);
                }
            }
        }
        //? }
    }

    //? if <1.21.4 {
    @Unique
    private Object[][] nephritis$buildNeighbourGrid(FastStatePropertyLayout layout) {
        int count = layout.count();
        Object[][] grid = new Object[count][];
        for (int s = 0; s < count; s++) {
            int sz = layout.valueTableSize(s);
            if (sz <= 0) continue;
            Property<?> prop = layout.propAt(s);
            Map<Comparable<?>, S> rowMap = this.neighbours.row(prop);
            if (rowMap == null || rowMap.isEmpty()) continue;
            Object[] row = new Object[sz];
            for (Map.Entry<Comparable<?>, S> e : rowMap.entrySet()) {
                int vi = layout.valueIndex(s, e.getKey());
                if (vi >= 0 && vi < sz) {
                    row[vi] = e.getValue();
                }
            }
            grid[s] = row;
        }
        return grid;
    }
    //? }
}
