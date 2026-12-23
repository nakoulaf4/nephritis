package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.TagKeyBitAccess;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(TagKey.class)
public abstract class TagKeyMixin implements TagKeyBitAccess {
    @Unique private int nephritis$wordIndex = -1;
    @Unique private long nephritis$wordMask;
    @Unique private int nephritis$emptyEpoch = -1;

    @Override
    public int nephritis$wordIndex() {
        return this.nephritis$wordIndex;
    }

    @Override
    public long nephritis$wordMask() {
        return this.nephritis$wordMask;
    }

    @Override
    public void nephritis$setBit(int wordIndex, long wordMask) {
        this.nephritis$wordMask = wordMask;
        this.nephritis$wordIndex = wordIndex;
    }

    @Override
    public int nephritis$emptyEpoch() {
        return this.nephritis$emptyEpoch;
    }

    @Override
    public void nephritis$setEmptyEpoch(int epoch) {
        this.nephritis$emptyEpoch = epoch;
    }
}
