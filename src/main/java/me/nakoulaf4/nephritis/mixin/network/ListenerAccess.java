package me.nakoulaf4.nephritis.mixin.network;

import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

//? if <1.21 {
@Mixin(net.minecraft.server.network.ServerGamePacketListenerImpl.class)
//? } else {
/*@Mixin(net.minecraft.server.network.ServerCommonPacketListenerImpl.class)
*///? }
public interface ListenerAccess {
    @Accessor("connection") Connection nephritis$connection();
}
