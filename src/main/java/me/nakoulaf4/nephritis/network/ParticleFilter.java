package me.nakoulaf4.nephritis.network;

import io.netty.channel.Channel;
import io.netty.channel.ChannelOutboundBuffer;

/**
 * Clean-room per-connection particle backpressure tracker and client particle-status filter helpers.
 * Never drops override/always-show particles and never affects healthy connections.
 */
public final class ParticleFilter {
    static final long BACKPRESSURE_WINDOW_NANOS = 250_000_000L;

    public static final class BackpressureState {
        private long backedUpSinceNanos;

        public boolean shouldShed(Channel channel, long thresholdBytes, long nowNanos) {
            if (channel == null || !channel.isActive()) {
                backedUpSinceNanos = 0L;
                return false;
            }
            ChannelOutboundBuffer outbound = channel.unsafe() != null ? channel.unsafe().outboundBuffer() : null;
            long pending = outbound != null ? outbound.totalPendingWriteBytes() : 0L;
            if (pending < thresholdBytes) {
                backedUpSinceNanos = 0L;
                return false;
            }
            if (backedUpSinceNanos == 0L) {
                backedUpSinceNanos = nowNanos == 0L ? 1L : nowNanos;
                return false;
            }
            if (nowNanos - backedUpSinceNanos >= BACKPRESSURE_WINDOW_NANOS) {
                NetworkMetrics.recordParticleShed();
                return true;
            }
            return false;
        }

        public void reset() {
            backedUpSinceNanos = 0L;
        }
    }

    public interface Holder {
        BackpressureState nephritis$backpressure();
    }

    private ParticleFilter() {}

    /**
     * Evaluate vanilla ParticleStatus reduction rules for non-alwaysShow particles:
     * 0 = keep unchanged (ALL), 1 = drop (MINIMAL or 1/3 DECREASED), 2 = keep & mark alwaysShow (2/3 DECREASED).
     */
    public static int evaluateStatus(int statusOrdinal, int roll0to2) {
        if (statusOrdinal == 0) return 0; // ALL
        if (statusOrdinal == 2) { // MINIMAL
            NetworkMetrics.recordParticleFiltered();
            return 1;
        }
        // DECREASED: vanilla client drops 1/3; drop 1/3 server-side and mark kept 2/3 alwaysShow.
        if (roll0to2 == 0) {
            NetworkMetrics.recordParticleFiltered();
            return 1;
        }
        return 2;
    }
}
