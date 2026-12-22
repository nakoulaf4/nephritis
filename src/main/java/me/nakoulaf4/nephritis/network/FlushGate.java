package me.nakoulaf4.nephritis.network;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;

/**
 * One gate per socket. Only consecutive eligible play writes share a flush.
 * A write without an explicit flush never starts a timer.
 */
final class FlushGate extends ChannelDuplexHandler implements Runnable {
    static final int OTHER = 0, ENTITY = 1, CHUNK = 2, SMALL = 3;
    private final ToIntFunction<Object> classify;
    private final boolean consolidate;
    private ChannelHandlerContext context;
    private BufferedWrites.Owner sender;
    private boolean queued, requested, eligible;
    private boolean inTick;
    private ScheduledFuture<?> deadline;
    private int requests;
    int writing;

    FlushGate(ToIntFunction<Object> classify, boolean consolidate) {
        this.classify = classify;
        this.consolidate = consolidate;
    }

    @Override public void handlerAdded(ChannelHandlerContext ctx) { context = ctx; }

    void attach(BufferedWrites.Owner owner, BufferedWrites writes) {
        sender = owner;
        owner.nephritis$install(writes);
    }

    void startTick() {
        endTick();
        inTick = true;
    }

    void endTick() {
        inTick = false;
        if (context != null) drain(context);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        int kind = classify.applyAsInt(msg);
        if (kind == OTHER) drain(ctx);
        int previous = writing;
        writing = kind;
        eligible = kind != OTHER;
        try {
            ctx.write(msg, promise);
        } finally {
            writing = previous;
        }
    }

    @Override
    public void flush(ChannelHandlerContext ctx) {
        requested = true;
        if (!consolidate || !eligible || !ctx.channel().isWritable() || ++requests >= 128) {
            drain(ctx);
            return;
        }
        eligible = false;
        if (inTick) {
            // Never wait for the next tick or for a stalled server thread.
            if (deadline == null) {
                try {
                    deadline = ctx.executor().schedule(this::endTick, 2, TimeUnit.MILLISECONDS);
                } catch (RuntimeException shuttingDown) {
                    endTick();
                }
            }
        } else if (!queued) {
            queued = true;
            try {
                ctx.executor().execute(this);
            } catch (RuntimeException shuttingDown) {
                queued = false;
                drain(ctx);
            }
        }
    }

    @Override
    public void run() {
        queued = false;
        if (context != null) drain(context);
    }

    private void drain(ChannelHandlerContext ctx) {
        if (!requested) return;
        if (deadline != null) {
            deadline.cancel(false);
            deadline = null;
        }
        requested = eligible = false;
        requests = 0;
        ctx.flush();
    }

    @Override
    public void channelWritabilityChanged(ChannelHandlerContext ctx) {
        if (!ctx.channel().isWritable()) drain(ctx);
        ctx.fireChannelWritabilityChanged();
    }

    @Override public void close(ChannelHandlerContext ctx, ChannelPromise promise) {
        drain(ctx);
        ctx.close(promise);
    }

    @Override public void disconnect(ChannelHandlerContext ctx, ChannelPromise promise) {
        drain(ctx);
        ctx.disconnect(promise);
    }

    @Override public void handlerRemoved(ChannelHandlerContext ctx) {
        if (sender != null) {
            sender.nephritis$install(null);
            sender = null;
        }
        drain(ctx);
        context = null;
    }
}
