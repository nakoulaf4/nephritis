package me.nakoulaf4.nephritis.soa;

public interface EntitySoAAccess {
    int nephritis$soaId();

    void nephritis$setSoaId(int id);

    EntitySoAStore nephritis$soaStore();

    void nephritis$setSoaStore(EntitySoAStore store);

    int nephritis$soaWakeTick();

    void nephritis$setSoaWakeTick(int tick);
}
