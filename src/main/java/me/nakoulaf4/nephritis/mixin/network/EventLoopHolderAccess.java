package me.nakoulaf4.nephritis.mixin.network;

import org.spongepowered.asm.mixin.Mixin;

//? if <1.21.11 {
import net.minecraft.server.network.ServerConnectionListener;

@Mixin(ServerConnectionListener.class)
public interface EventLoopHolderAccess {}
//? } else {
/*import io.netty.channel.IoHandlerFactory;
import net.minecraft.server.network.EventLoopGroupHolder;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.concurrent.ThreadFactory;

@Mixin(EventLoopGroupHolder.class)
public interface EventLoopHolderAccess {
    @Accessor("type") String nephritis$type();
    @Invoker("createThreadFactory") ThreadFactory nephritis$createThreadFactory();
    @Invoker("ioHandlerFactory") IoHandlerFactory nephritis$ioHandlerFactory();
}
*///? }
