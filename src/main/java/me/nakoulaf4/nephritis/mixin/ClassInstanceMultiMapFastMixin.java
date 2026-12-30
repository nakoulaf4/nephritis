package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.IndexedSwapList;
import net.minecraft.util.ClassInstanceMultiMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Mixin(ClassInstanceMultiMap.class)
public abstract class ClassInstanceMultiMapFastMixin<T> {
    @Shadow @Final private Map<Class<?>, List<T>> byClass;
    @Shadow @Final private Class<T> baseClass;
    @Mutable @Shadow @Final private List<T> allInstances;

    @Inject(method = "<init>(Ljava/lang/Class;)V", at = @At("TAIL"))
    private void nephritis$installSwapList(Class<T> base, CallbackInfo ci) {
        IndexedSwapList<T> fast = new IndexedSwapList<>();
        if (this.allInstances != null && !this.allInstances.isEmpty()) {
            fast.addAll(this.allInstances);
        }
        this.allInstances = fast;
        this.byClass.put(this.baseClass, fast);
    }

    @Redirect(
        method = "find",
        at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
        require = 0
    )
    private Object nephritis$fastFindList(Map<Class<?>, List<T>> map, Object keyObj, Function<Class<?>, List<T>> fn) {
        List<T> existing = map.get(keyObj);
        if (existing != null) return existing;
        Class<?> cls = (Class<?>) keyObj;
        IndexedSwapList<T> list = new IndexedSwapList<>();
        List<T> all = this.allInstances;
        for (int i = 0, n = all.size(); i < n; i++) {
            T elem = all.get(i);
            if (cls.isInstance(elem)) {
                list.add(elem);
            }
        }
        map.put(cls, list);
        return list;
    }
}
