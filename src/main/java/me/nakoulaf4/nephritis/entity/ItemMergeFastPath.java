package me.nakoulaf4.nephritis.entity;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

public final class ItemMergeFastPath {
    private static final String ENABLED_PROP = "nephritis.entity.itemmerge";

    private static volatile boolean enabled = readBoolean(ENABLED_PROP, true);
    private static final AtomicLong skipped = new AtomicLong();
    private static final AtomicLong scanned = new AtomicLong();

    private ItemMergeFastPath() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean canSkip(ItemEntity self) {
        if (!enabled || self == null) return false;
        if (!(self.level() instanceof ServerLevel level)) return false;
        AABB box = self.getBoundingBox();
        if (EntityQueryIndex.isProvablyAloneOfClass(
            level, self, ItemEntity.class,
            box.minX - 0.5D, box.minY, box.minZ - 0.5D,
            box.maxX + 0.5D, box.maxY, box.maxZ + 0.5D
        )) {
            skipped.incrementAndGet();
            return true;
        }
        scanned.incrementAndGet();
        return false;
    }

    public static String status() {
        if (NephritisMixinPlugin.isItemMergeCompatActive()) {
            return "YIELDED (" + NephritisMixinPlugin.detectedItemMergeMod() + ")";
        }
        if (NephritisMixinPlugin.shouldYieldEntityQuery()) {
            return "YIELDED (" + NephritisMixinPlugin.detectedAsyncEntityMod() + ")";
        }
        long s = skipped.get();
        long c = scanned.get();
        long total = s + c;
        double rate = total == 0L ? 0.0D : (100.0D * s) / total;
        return (enabled ? "ON" : "OFF")
            + " skipped=" + s + "/" + total
            + String.format(Locale.ROOT, " (%.1f%%)", rate);
    }

    private static boolean readBoolean(String prop, boolean fallback) {
        String value = System.getProperty(prop);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
