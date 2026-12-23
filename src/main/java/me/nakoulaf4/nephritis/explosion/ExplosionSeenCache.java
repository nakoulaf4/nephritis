package me.nakoulaf4.nephritis.explosion;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicInteger;

public final class ExplosionSeenCache {
    private static final AtomicInteger BLOCK_EPOCH = new AtomicInteger();

    private static Explosion explosion;
    private static Entity entity;
    private static double cx, cy, cz;
    private static float value;
    private static int epoch;
    private static AABB box;
    private static Item feet;
    private static boolean valid;

    private ExplosionSeenCache() {}

    public static int blockEpoch() {
        return BLOCK_EPOCH.get();
    }

    public static void bumpBlockEpoch() {
        BLOCK_EPOCH.incrementAndGet();
    }

    public static void stash(Explosion ex, Entity e, Vec3 center, float v) {
        if (!ExplosionOptimizer.isServerThread(e.level())) return;
        explosion = ex;
        entity = e;
        cx = center.x;
        cy = center.y;
        cz = center.z;
        value = v;
        epoch = BLOCK_EPOCH.get();
        box = e.getBoundingBox();
        feet = feetItem(e);
        valid = false;
    }

    public static void afterHurt(Explosion ex, Entity e) {
        if (!ExplosionOptimizer.isServerThread(e.level())) return;
        valid = explosion == ex && entity == e && epoch == BLOCK_EPOCH.get()
            && box != null && box.equals(e.getBoundingBox()) && feet == feetItem(e);
    }

    public static float take(Explosion ex, Entity e, Vec3 center) {
        if (!ExplosionOptimizer.isServerThread(e.level())) return Float.NaN;
        boolean ok = valid && explosion == ex && entity == e
            && cx == center.x && cy == center.y && cz == center.z
            && epoch == BLOCK_EPOCH.get()
            && box != null && box.equals(e.getBoundingBox())
            && feet == feetItem(e);
        float v = value;
        clear();
        return ok ? v : Float.NaN;
    }

    public static void clear() {
        explosion = null;
        entity = null;
        box = null;
        feet = null;
        valid = false;
    }

    private static Item feetItem(Entity e) {
        return e instanceof LivingEntity le ? le.getItemBySlot(EquipmentSlot.FEET).getItem() : null;
    }
}
