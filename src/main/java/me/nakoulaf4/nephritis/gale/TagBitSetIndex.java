package me.nakoulaf4.nephritis.gale;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;

import java.util.Collection;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class TagBitSetIndex {
    public static final long[] EMPTY_BITS = new long[0];

    private static final class RegistrySlots {
        final ConcurrentHashMap<TagKey<?>, Integer> indices = new ConcurrentHashMap<>();
        final AtomicInteger nextIndex = new AtomicInteger();
        final AtomicInteger epoch = new AtomicInteger(1);

        int getOrAssign(TagKey<?> tag) {
            Integer existing = indices.get(tag);
            if (existing != null) {
                return existing;
            }
            int assigned = indices.computeIfAbsent(tag, k -> {
                epoch.incrementAndGet();
                return nextIndex.getAndIncrement();
            });
            return assigned;
        }
    }

    private static final ConcurrentHashMap<ResourceKey<? extends Registry<?>>, RegistrySlots> REGISTRIES =
        new ConcurrentHashMap<>();

    private TagBitSetIndex() {}

    public static <T> long[] buildBitSet(Collection<TagKey<T>> tags) {
        if (tags == null || tags.isEmpty()) {
            return EMPTY_BITS;
        }
        int maxWord = -1;
        for (TagKey<T> tag : tags) {
            if (tag == null) continue;
            TagKeyBitAccess acc = (TagKeyBitAccess) (Object) tag;
            int w = acc.nephritis$wordIndex();
            if (w < 0) {
                int bit = assignBit(tag);
                w = bit >>> 6;
            }
            if (w > maxWord) maxWord = w;
        }
        if (maxWord < 0) return EMPTY_BITS;
        long[] bits = new long[maxWord + 1];
        for (TagKey<T> tag : tags) {
            if (tag == null) continue;
            TagKeyBitAccess acc = (TagKeyBitAccess) (Object) tag;
            int w = acc.nephritis$wordIndex();
            if (w >= 0 && w < bits.length) {
                bits[w] |= acc.nephritis$wordMask();
            }
        }
        return bits;
    }

    public static boolean resolveUnboundOrEmpty(TagKey<?> tag) {
        TagKeyBitAccess acc = (TagKeyBitAccess) (Object) tag;
        RegistrySlots slots = REGISTRIES.get(tag.registry());
        if (slots == null) {
            return true;
        }
        int currentEpoch = slots.epoch.get();
        if (acc.nephritis$emptyEpoch() == currentEpoch) {
            return true;
        }
        Integer idx = slots.indices.get(tag);
        if (idx != null) {
            int bit = idx;
            acc.nephritis$setBit(bit >>> 6, 1L << bit);
            return false;
        }
        acc.nephritis$setEmptyEpoch(currentEpoch);
        return true;
    }

    private static int assignBit(TagKey<?> tag) {
        RegistrySlots slots = REGISTRIES.computeIfAbsent(tag.registry(), k -> new RegistrySlots());
        int bit = slots.getOrAssign(tag);
        ((TagKeyBitAccess) (Object) tag).nephritis$setBit(bit >>> 6, 1L << bit);
        return bit;
    }
}
