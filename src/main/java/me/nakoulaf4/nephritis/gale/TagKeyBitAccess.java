package me.nakoulaf4.nephritis.gale;

public interface TagKeyBitAccess {
    int nephritis$wordIndex();
    long nephritis$wordMask();
    void nephritis$setBit(int wordIndex, long wordMask);
    int nephritis$emptyEpoch();
    void nephritis$setEmptyEpoch(int epoch);
}
