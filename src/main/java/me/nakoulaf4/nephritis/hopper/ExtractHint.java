package me.nakoulaf4.nephritis.hopper;

public interface ExtractHint {
    int nephritis$getExtractHint();
    void nephritis$setExtractHint(int hint);
    default boolean nephritis$isKnownEmpty() { return false; }
    default void nephritis$setKnownEmpty(boolean empty) {}
}
