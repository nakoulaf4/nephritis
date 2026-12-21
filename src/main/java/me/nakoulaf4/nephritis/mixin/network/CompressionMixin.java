package me.nakoulaf4.nephritis.mixin.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import me.nakoulaf4.nephritis.mixin.NephritisMixinPlugin;
import me.nakoulaf4.nephritis.network.NetworkPipeline;
import me.nakoulaf4.nephritis.network.ZlibEncoder;
import net.minecraft.network.CompressionEncoder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.zip.Deflater;

@Mixin(CompressionEncoder.class)
public abstract class CompressionMixin {
    @Shadow @Final private Deflater deflater;
    @Shadow private int threshold;
    @Unique private static final boolean nephritis$nativeZlib = NephritisMixinPlugin.network().nativeZlib();
    @Unique private static final boolean nephritis$cache = NephritisMixinPlugin.network().chunkCache();

    @Inject(method = "encode(Lio/netty/channel/ChannelHandlerContext;Lio/netty/buffer/ByteBuf;Lio/netty/buffer/ByteBuf;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void nephritis$encode(ChannelHandlerContext ctx, ByteBuf input, ByteBuf output, CallbackInfo ci) {
        if (ctx.handler().getClass() == CompressionEncoder.class
            && ZlibEncoder.encode(input, output, deflater, threshold, nephritis$nativeZlib,
                nephritis$cache && input.readableBytes() >= ZlibEncoder.LARGE && NetworkPipeline.writingChunk(ctx))) {
            ci.cancel();
        }
    }
}
