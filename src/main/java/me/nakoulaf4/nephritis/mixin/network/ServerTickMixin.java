package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.PhaseFlush;
import me.nakoulaf4.nephritis.network.TickWindow;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Priority 500 so HEAD runs before Fabric START_SERVER_TICK (priority 1000).
@Mixin(value = MinecraftServer.class, priority = 500)
public abstract class ServerTickMixin {
    @Unique private static final boolean nephritis$tickFlush = NephritisMixinPlugin.network().tickFlush();
    @Unique private static final boolean nephritis$phaseFlush = NephritisMixinPlugin.network().phaseFlush();

    @Inject(method = "tickServer", at = @At("HEAD"), require = 0)
    private void nephritis$beginNetworkTick(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.beginBeforeTick();
        if (nephritis$tickFlush) TickWindow.begin();
    }

    @Inject(method = "tickChildren", at = @At("HEAD"), require = 0)
    private void nephritis$handoffBeforeTick(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.handoffToTickChildren();
    }

    @Inject(method = "tickChildren", at = @At("RETURN"), require = 0)
    private void nephritis$beginAfterTick(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.beginAfterTick();
    }

    //? if >=1.21 {
    /*@Inject(method = "waitUntilNextTick", at = @At("HEAD"), require = 0)
    private void nephritis$enterWaitPhase(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.enterWaitPhase();
    }

    @Inject(method = "waitUntilNextTick", at = @At("RETURN"), require = 0)
    private void nephritis$exitWaitPhase(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.exitWaitPhase();
    }

    @Inject(method = "pollTask", at = @At("HEAD"), require = 0)
    private void nephritis$beforePollTask(CallbackInfoReturnable<Boolean> cir) {
        if (nephritis$phaseFlush) PhaseFlush.beforePollTask();
    }

    @Inject(method = "pollTask", at = @At("RETURN"), require = 0)
    private void nephritis$afterPollTask(CallbackInfoReturnable<Boolean> cir) {
        if (nephritis$phaseFlush) PhaseFlush.afterPollTask(Boolean.TRUE.equals(cir.getReturnValue()));
    }

    @Inject(method = "waitForTasks", at = @At("HEAD"), require = 0)
    private void nephritis$beforeWaitForTasks(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.beforeWaitForTasks();
    }
    *///? }

    //? if >=1.21.11 {
    /*@Inject(method = "processPacketsAndTick", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V", shift = At.Shift.BEFORE))
    private void nephritis$beforePacketBatch(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.beginPacketBatch();
    }

    @Inject(method = "processPacketsAndTick", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V", shift = At.Shift.AFTER))
    private void nephritis$afterPacketBatch(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.endPacketBatch();
    }
    *///? } elif >=1.21.10 {
    /*@Inject(method = {"runServer", "waitUntilNextTick"}, require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V", shift = At.Shift.BEFORE))
    private void nephritis$beforePacketBatch(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.beginPacketBatch();
    }

    @Inject(method = {"runServer", "waitUntilNextTick"}, require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V", shift = At.Shift.AFTER))
    private void nephritis$afterPacketBatch(CallbackInfo ci) {
        if (nephritis$phaseFlush) PhaseFlush.endPacketBatch();
    }
    *///? }
}
