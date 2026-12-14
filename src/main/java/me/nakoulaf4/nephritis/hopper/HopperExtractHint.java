package me.nakoulaf4.nephritis.hopper;

import me.nakoulaf4.nephritis.monitor.NephritisProfiler;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
//? if forge {
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
//? }

import java.util.stream.IntStream;

public final class HopperExtractHint {
    private HopperExtractHint() {}

    public static int[] reorderArray(Container container, Direction direction, int[] slots) {
        if (!(container instanceof ExtractHint hintAccess) || container instanceof HopperBlockEntity) {
            return slots;
        }
        long start = NephritisProfiler.start();
        try {
            if (slots.length <= 1) {
                return slots;
            }
            int hint = hintAccess.nephritis$getExtractHint();
            int hintPosition = indexOf(slots, hint);
            if (hintPosition >= 0 && !container.getItem(hint).isEmpty()) {
                return hintPosition == 0 ? slots : rotateArray(slots, hintPosition);
            }
            for (int i = 0; i < slots.length; i++) {
                int slot = slots[i];
                if (!container.getItem(slot).isEmpty()) {
                    hintAccess.nephritis$setExtractHint(slot);
                    return i == 0 ? slots : rotateArray(slots, i);
                }
            }
            hintAccess.nephritis$setExtractHint(container.getContainerSize());
            return slots;
        } finally {
            NephritisProfiler.record(NephritisProfiler.Bucket.HOPPER_HINT, start);
        }
    }

    public static IntStream reorder(Container container, Direction direction, IntStream vanillaSlots) {
        if (!(container instanceof ExtractHint) || container instanceof HopperBlockEntity) {
            return vanillaSlots;
        }
        return IntStream.of(reorderArray(container, direction, vanillaSlots.toArray()));
    }

    //? if forge {
    public static Boolean extractFromHandler(Hopper dest, IItemHandler handler, ExtractHint hintAccess) {
        long start = NephritisProfiler.start();
        try {
            if (hintAccess.nephritis$isKnownEmpty()) {
                return Boolean.FALSE;
            }
            int slots = handler.getSlots();
            if (slots <= 0) {
                hintAccess.nephritis$setExtractHint(0);
                hintAccess.nephritis$setKnownEmpty(true);
                return Boolean.FALSE;
            }

            int hint = hintAccess.nephritis$getExtractHint();
            int startSlot = (hint >= 0 && hint < slots) ? hint : 0;
            int firstNonEmpty = -1;
            int destSize = dest.getContainerSize();
            int destMax = dest.getMaxStackSize();

            for (int offset = 0; offset < slots; offset++) {
                int slot = (startSlot + offset) % slots;
                ItemStack simulated = handler.extractItem(slot, 1, true);
                if (simulated.isEmpty()) {
                    continue;
                }
                if (firstNonEmpty < 0) {
                    firstNonEmpty = slot;
                }

                for (int destSlot = 0; destSlot < destSize; destSlot++) {
                    if (!dest.canPlaceItem(destSlot, simulated)) {
                        continue;
                    }
                    ItemStack destStack = dest.getItem(destSlot);
                    if (destStack.isEmpty()
                        || (destStack.getCount() < destStack.getMaxStackSize()
                            && destStack.getCount() < destMax
                            && ItemHandlerHelper.canItemStacksStack(simulated, destStack))) {
                        if (hint != firstNonEmpty) {
                            hintAccess.nephritis$setExtractHint(firstNonEmpty);
                        }
                        ItemStack extracted = handler.extractItem(slot, 1, false);
                        if (extracted.isEmpty()) {
                            break;
                        }
                        if (destStack.isEmpty()) {
                            dest.setItem(destSlot, extracted);
                        } else {
                            destStack.grow(1);
                            dest.setItem(destSlot, destStack);
                        }
                        dest.setChanged();
                        return Boolean.TRUE;
                    }
                }
            }

            hintAccess.nephritis$setExtractHint(firstNonEmpty >= 0 ? firstNonEmpty : slots);
            hintAccess.nephritis$setKnownEmpty(firstNonEmpty < 0);
            return Boolean.FALSE;
        } finally {
            NephritisProfiler.record(NephritisProfiler.Bucket.HOPPER_HINT, start);
        }
    }
    //? }

    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == value) return i;
        }
        return -1;
    }

    private static int[] rotateArray(int[] values, int offset) {
        int[] rotated = new int[values.length];
        System.arraycopy(values, offset, rotated, 0, values.length - offset);
        System.arraycopy(values, 0, rotated, values.length - offset, offset);
        return rotated;
    }
}
