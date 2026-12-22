package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.MobTrafficControl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

//? if <1.21.10 {
import java.util.function.Consumer;
//? }

@Mixin(ServerEntity.class)
public abstract class MobVelocityMixin {
    @Shadow @Final private Entity entity;
    @Shadow private int tickCount;

    @Unique private static final int nephritis$interval = NephritisMixinPlugin.network().mobVelocityInterval();
    @Unique private int nephritis$lastVelocityTick = -1;

    //? if <1.21.10 {
    @Redirect(method = "sendChanges", require = 0, at = @At(value = "INVOKE",
        target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"))
    private void nephritis$thinBroadcastVelocity(Consumer<Packet<?>> broadcast, Object packet) {
        if (packet instanceof ClientboundSetEntityMotionPacket) {
            if (!MobTrafficControl.shouldSendVelocity(entity, entity.getDeltaMovement(), tickCount, nephritis$lastVelocityTick, nephritis$interval)) {
                return;
            }
            nephritis$lastVelocityTick = tickCount;
        }
        broadcast.accept((Packet<?>) packet);
    }
    //? } else {
    /*@Redirect(method = "sendChanges", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerEntity$Synchronizer;sendToTrackingPlayers(Lnet/minecraft/network/protocol/Packet;)V"))
    private void nephritis$thinSyncVelocity(ServerEntity.Synchronizer synchronizer,
                                            Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> packet) {
        if (packet instanceof ClientboundSetEntityMotionPacket) {
            if (!MobTrafficControl.shouldSendVelocity(entity, entity.getDeltaMovement(), tickCount, nephritis$lastVelocityTick, nephritis$interval)) {
                return;
            }
            nephritis$lastVelocityTick = tickCount;
        }
        synchronizer.sendToTrackingPlayers(packet);
    }
    *///? }
}
