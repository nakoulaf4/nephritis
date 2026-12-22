package me.nakoulaf4.nephritis.network;

import java.util.ArrayList;

/**
 * Lazy server-thread flush-hold coordinator for tick phases outside vanilla's
 * tickChildren suspension window: before-tick hooks, after-tick hooks, and the
 * inter-tick client-packet phase (bounded by a 1 ms latency cap).
 *
 * Only connections that actually receive a non-terminal server-thread write
 * while a phase is armed enter the held list, so idle players incur zero work
 * and zero empty flush wakeups.
 */
public final class PhaseFlush {
    public interface Holder {
        boolean nephritis$isSuspended();
        void nephritis$beginPhaseHold();
        void nephritis$endPhaseHold();
    }

    static final long PACKET_PHASE_CAP_NANOS = 1_000_000L;

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

    private static final class State {
        final ArrayList<Holder> held = new ArrayList<>(16);
        boolean inTickServer;
        boolean inWaitPhase;
        boolean armed;
        boolean packetPhase;
        long holdStartNanos;
    }

    private PhaseFlush() {}

    public static boolean isArmed() {
        return STATE.get().armed;
    }

    /** Called lazily by ServerCommonPacketListenerImpl.send when flushing is not yet suspended. */
    public static void holdIfArmed(Holder holder) {
        State s = STATE.get();
        if (!s.armed || holder.nephritis$isSuspended()) return;
        holder.nephritis$beginPhaseHold();
        s.held.add(holder);
        NetworkMetrics.recordPhaseHold();
    }

    public static void beginBeforeTick() {
        State s = STATE.get();
        // Defensively drain any packet-phase holds before entering a tick.
        if (s.armed) flushAndDisarm(s);
        s.inTickServer = true;
        s.packetPhase = false;
        s.armed = true;
    }

    /**
     * Vanilla's tickChildren immediately calls suspendFlushing() on every player
     * and calls resumeFlushing() at the end of tickChildren. Hand off any
     * before-tick holds seamlessly without an extra intermediate flush.
     */
    public static void handoffToTickChildren() {
        State s = STATE.get();
        s.armed = false;
        s.packetPhase = false;
        s.held.clear();
    }

    public static void beginAfterTick() {
        State s = STATE.get();
        if (!s.inTickServer) return;
        s.packetPhase = false;
        s.armed = true;
    }

    public static void endTickServer() {
        State s = STATE.get();
        s.inTickServer = false;
        if (s.armed || !s.held.isEmpty()) flushAndDisarm(s);
    }

    public static void enterWaitPhase() {
        State s = STATE.get();
        s.inWaitPhase = true;
    }

    public static void exitWaitPhase() {
        State s = STATE.get();
        s.inWaitPhase = false;
        if (s.packetPhase || !s.held.isEmpty()) flushAndDisarm(s);
    }

    public static void beforePollTask() {
        State s = STATE.get();
        if (s.inTickServer || !s.inWaitPhase) return;
        if (!s.armed) {
            s.armed = true;
            s.packetPhase = true;
            s.holdStartNanos = System.nanoTime();
        }
    }

    public static void afterPollTask(boolean ranTask) {
        State s = STATE.get();
        if (!s.packetPhase) return;
        if (!ranTask || (!s.held.isEmpty() && System.nanoTime() - s.holdStartNanos >= PACKET_PHASE_CAP_NANOS)) {
            flushAndDisarm(s);
        }
    }

    public static void beginPacketBatch() {
        State s = STATE.get();
        if (s.inTickServer) return;
        if (!s.armed) {
            s.armed = true;
            s.packetPhase = true;
            s.holdStartNanos = System.nanoTime();
        }
    }

    public static void endPacketBatch() {
        State s = STATE.get();
        if (s.packetPhase || !s.held.isEmpty()) flushAndDisarm(s);
    }

    public static void beforeWaitForTasks() {
        State s = STATE.get();
        if (s.packetPhase || !s.held.isEmpty()) flushAndDisarm(s);
    }

    private static void flushAndDisarm(State s) {
        s.armed = false;
        s.packetPhase = false;
        int n = s.held.size();
        if (n == 0) return;
        for (int i = 0; i < n; i++) {
            Holder holder = s.held.get(i);
            try {
                if (holder.nephritis$isSuspended()) {
                    holder.nephritis$endPhaseHold();
                    NetworkMetrics.recordPhaseFlush();
                }
            } catch (RuntimeException ignored) {
                // Closing connection cleans up its own pipeline.
            }
        }
        s.held.clear();
    }
}
