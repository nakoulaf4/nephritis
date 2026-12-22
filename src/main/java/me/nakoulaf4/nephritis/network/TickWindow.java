package me.nakoulaf4.nephritis.network;

import io.netty.channel.EventLoop;

import java.util.ArrayList;
import java.util.concurrent.RejectedExecutionException;

/**
 * Two ordering markers per active connection, independent of the number of
 * packets. Only the sending server thread owns the list. The socket event loop
 * alone touches the gate and the buffers.
 */
public final class TickWindow {
    private static final ThreadLocal<Group> LOCAL = new ThreadLocal<>();
    private static final class Group {
        final ArrayList<TickWindow> windows = new ArrayList<>();
        boolean active;
    }

    private final EventLoop loop;
    private final Runnable open, close;
    private Group owner;

    TickWindow(EventLoop loop, FlushGate gate) {
        this.loop = loop;
        open = gate::startTick;
        close = gate::endTick;
    }

    public static void begin() {
        Group group = LOCAL.get();
        if (group == null) {
            group = new Group();
            LOCAL.set(group);
        } else if (group.active) {
            end();
        }
        group.active = true;
    }

    public void beforeSend() {
        Group group = LOCAL.get();
        if (group == null || !group.active || owner == group) return;
        try {
            loop.execute(open);
            owner = group;
            group.windows.add(this);
        } catch (RejectedExecutionException ignored) {
            // Channel shutdown owns outstanding writes.
        }
    }

    public static void end() {
        Group group = LOCAL.get();
        if (group == null) return;
        group.active = false;
        for (int i = 0; i < group.windows.size(); i++) {
            TickWindow window = group.windows.get(i);
            window.owner = null;
            try {
                window.loop.execute(window.close);
            } catch (RejectedExecutionException ignored) {
                // An inactive channel releases any pending buffers in channelInactive.
            }
        }
        group.windows.clear();
    }
}
