package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import me.nakoulaf4.nephritis.gale.TagBitSetIndex;
import me.nakoulaf4.nephritis.gale.TagKeyBitAccess;
import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import net.minecraft.core.Holder;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

@Mixin(Holder.Reference.class)
public abstract class HolderReferenceTagMixin<T> {
    @Unique
    private volatile long[] nephritis$tagBits;

    @Inject(method = "bindTags(Ljava/util/Collection;)V", at = @At("TAIL"))
    private void nephritis$buildTagBits(Collection<TagKey<T>> tags, CallbackInfo ci) {
        this.nephritis$tagBits = TagBitSetIndex.buildBitSet(tags);
        PathTypeFastAccess.invalidate();
    }

    @Inject(method = "is(Lnet/minecraft/tags/TagKey;)Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$isTagFast(TagKey<T> tag, CallbackInfoReturnable<Boolean> cir) {
        if (!GaleOptimizations.isEnabled() || tag == null) return;
        long[] bits = this.nephritis$tagBits;
        if (bits == null) return;
        TagKeyBitAccess acc = (TagKeyBitAccess) (Object) tag;
        int word = acc.nephritis$wordIndex();
        if (word >= 0) {
            GaleOptimizations.TAG_BIT_HITS.incrementAndGet();
            cir.setReturnValue(word < bits.length && (bits[word] & acc.nephritis$wordMask()) != 0L);
            return;
        }
        if (TagBitSetIndex.resolveUnboundOrEmpty(tag)) {
            GaleOptimizations.TAG_BIT_HITS.incrementAndGet();
            cir.setReturnValue(false);
            return;
        }
        word = acc.nephritis$wordIndex();
        if (word >= 0) {
            GaleOptimizations.TAG_BIT_HITS.incrementAndGet();
            cir.setReturnValue(word < bits.length && (bits[word] & acc.nephritis$wordMask()) != 0L);
        }
    }
}
