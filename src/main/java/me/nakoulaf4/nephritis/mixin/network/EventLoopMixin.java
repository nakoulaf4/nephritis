package me.nakoulaf4.nephritis.mixin.network;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.EventLoopGroup;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.NetworkEventLoops;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConnectionListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerConnectionListener.class)
public abstract class EventLoopMixin {
    @Shadow @Final private MinecraftServer server;
    @Unique private static volatile EventLoopGroup nephritis$customGroup;

    @Unique
    private static int nephritis$maxPlayers(MinecraftServer server) {
        if (server instanceof net.minecraft.server.dedicated.DedicatedServer dedicated) {
            //? if >=1.21.10 {
            /*return dedicated.getProperties().maxPlayers.get();
            *///? } else {
            return dedicated.getProperties().maxPlayers;
            //? }
        }
        return server.getPlayerList() != null ? server.getMaxPlayers() : 0;
    }

    //? if >=1.21.11 {
    /*@Redirect(method = "startTcpServerListener", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/EventLoopGroupHolder;eventLoopGroup()Lio/netty/channel/EventLoopGroup;"))
    private EventLoopGroup nephritis$selectGroup(net.minecraft.server.network.EventLoopGroupHolder holder) {
        int threads = NetworkEventLoops.resolveThreadCount(
            NephritisMixinPlugin.network().networkThreads(), nephritis$maxPlayers(server), server.isDedicatedServer());
        if (threads <= 0 || !(holder instanceof EventLoopHolderAccess access)) {
            return holder.eventLoopGroup();
        }
        EventLoopGroup existing = nephritis$customGroup;
        if (existing != null && !existing.isShuttingDown()) return existing;
        synchronized (EventLoopMixin.class) {
            existing = nephritis$customGroup;
            if (existing != null && !existing.isShuttingDown()) return existing;
            existing = NetworkEventLoops.createGroup(
                threads, access.nephritis$createThreadFactory(), access.nephritis$ioHandlerFactory(), access.nephritis$type());
            nephritis$customGroup = existing;
            return existing;
        }
    }
    *///? } else {
    @Redirect(method = "startTcpServerListener", require = 0, at = @At(value = "INVOKE", remap = false,
        target = "Lio/netty/bootstrap/ServerBootstrap;group(Lio/netty/channel/EventLoopGroup;)Lio/netty/bootstrap/ServerBootstrap;"))
    private ServerBootstrap nephritis$selectGroup(ServerBootstrap bootstrap, EventLoopGroup original) {
        int threads = NetworkEventLoops.resolveThreadCount(
            NephritisMixinPlugin.network().networkThreads(), nephritis$maxPlayers(server), server.isDedicatedServer());
        if (threads <= 0) {
            return bootstrap.group(original);
        }
        EventLoopGroup existing = nephritis$customGroup;
        if (existing == null || existing.isShuttingDown()) {
            synchronized (EventLoopMixin.class) {
                existing = nephritis$customGroup;
                if (existing == null || existing.isShuttingDown()) {
                    boolean epoll = original.getClass().getSimpleName().contains("Epoll");
                    var factory = new ThreadFactoryBuilder()
                        .setNameFormat(epoll ? "Netty Epoll Server IO #%d" : "Netty Server IO #%d")
                        .setDaemon(true)
                        .build();
                    existing = epoll
                        ? NetworkEventLoops.createEpollGroup(threads, factory)
                        : NetworkEventLoops.createNioGroup(threads, factory);
                    nephritis$customGroup = existing;
                }
            }
        }
        return bootstrap.group(existing);
    }
    //? }
}
