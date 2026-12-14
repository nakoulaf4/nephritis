package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.hopper.ExtractHint;
//? if >=1.21.1 {
/*import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;
*///? } else {
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
//? }
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RandomizableContainerBlockEntity.class)
public abstract class LootableContainerExtractHintMixin implements Container, ExtractHint {
    @Shadow
    @Nullable
    //? if >=1.21.1 {
    /*protected ResourceKey<LootTable> lootTable;
    *///? } else {
    protected ResourceLocation lootTable;
    //? }

    @Unique
    private int nephritis$extractHint = 0;

    @Unique
    private boolean nephritis$knownEmpty = false;

    @Override
    public int nephritis$getExtractHint() {
        return nephritis$extractHint;
    }

    @Override
    public void nephritis$setExtractHint(int hint) {
        nephritis$extractHint = Math.max(0, hint);
    }

    @Override
    public boolean nephritis$isKnownEmpty() {
        return nephritis$knownEmpty && lootTable == null;
    }

    @Override
    public void nephritis$setKnownEmpty(boolean empty) {
        nephritis$knownEmpty = empty && lootTable == null;
    }

    @Unique
    private void nephritis$advanceHintFrom(int from) {
        int size = getContainerSize();
        int next = size;
        for (int i = Math.max(0, from); i < size; i++) {
            if (!getItem(i).isEmpty()) {
                next = i;
                break;
            }
        }
        nephritis$extractHint = next;
    }

    @Inject(method = "setItem", at = @At("RETURN"))
    private void nephritis$onSetStack(int slot, ItemStack stack, CallbackInfo ci) {
        if (slot < 0 || slot >= getContainerSize()) return;
        if (stack.isEmpty()) {
            if (slot == nephritis$extractHint) {
                nephritis$advanceHintFrom(slot + 1);
            }
        } else {
            nephritis$knownEmpty = false;
            if (slot < nephritis$extractHint) {
                nephritis$extractHint = slot;
            }
        }
    }

    @Inject(method = "removeItem(II)Lnet/minecraft/world/item/ItemStack;", at = @At("RETURN"))
    private void nephritis$onRemoveStackAmount(int slot, int amount, CallbackInfoReturnable<ItemStack> cir) {
        if (slot >= 0 && slot < getContainerSize() && slot == nephritis$extractHint && getItem(slot).isEmpty()) {
            nephritis$advanceHintFrom(slot + 1);
        }
    }

    @Inject(method = "removeItemNoUpdate(I)Lnet/minecraft/world/item/ItemStack;", at = @At("RETURN"))
    private void nephritis$onRemoveStackAll(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if (slot >= 0 && slot < getContainerSize() && slot == nephritis$extractHint && getItem(slot).isEmpty()) {
            nephritis$advanceHintFrom(slot + 1);
        }
    }

    //? if >=1.21.1 {
    /*@Inject(method = "setLootTable(Lnet/minecraft/resources/ResourceKey;)V", at = @At("TAIL"))
    private void nephritis$onSetLootTable(@Nullable ResourceKey<LootTable> table, CallbackInfo ci) {
        nephritis$knownEmpty = false;
        nephritis$extractHint = 0;
    }
    *///? } else {
    @Inject(method = "clearContent()V", at = @At("RETURN"))
    private void nephritis$onClearContent(CallbackInfo ci) {
        nephritis$extractHint = getContainerSize();
        nephritis$knownEmpty = lootTable == null;
    }

    @Inject(method = "tryLoadLootTable(Lnet/minecraft/nbt/CompoundTag;)Z", at = @At("HEAD"))
    private void nephritis$onLoadNbt(CompoundTag tag, CallbackInfoReturnable<Boolean> cir) {
        nephritis$knownEmpty = false;
        nephritis$extractHint = 0;
    }

    @Inject(method = "unpackLootTable(Lnet/minecraft/world/entity/player/Player;)V", at = @At("TAIL"))
    private void nephritis$onUnpackLootTable(@Nullable Player player, CallbackInfo ci) {
        nephritis$knownEmpty = false;
        nephritis$extractHint = 0;
    }

    @Inject(method = "setLootTable(Lnet/minecraft/resources/ResourceLocation;J)V", at = @At("TAIL"))
    private void nephritis$onSetLootTable(ResourceLocation table, long seed, CallbackInfo ci) {
        nephritis$knownEmpty = false;
        nephritis$extractHint = 0;
    }
    //? }
}
