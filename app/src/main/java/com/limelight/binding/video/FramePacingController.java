package com.limelight.binding.video;

import com.limelight.preferences.PreferenceConfiguration;

/**
 * Pure frame presentation decision engine supporting standard Moonlight pacing modes plus
 * Phase 4 aggressive modes:
 *  - FRAME_PACING_ULTRA_LOW_LATENCY (EWMA / Warp): tracks decode time and arrival jitter via EWMA
 *    and dynamically warps presentation timestamps or bypasses VSync scheduling when backlog/jitter rises.
 *  - FRAME_PACING_RAW (Direct Present): immediately presents the latest decoded frame via
 *    releaseOutputBuffer(index, true) with zero smoothing or cadence filtering.
 */
final class FramePacingController {

    static final double EWMA_ALPHA = 0.15;
    static final long MAX_WARP_BACKSHIFT_NS = 2_000_000L; // 2.0 ms max past-shift for immediate VSync latch

    static final class Decision {
        boolean renderImmediate;
        long presentationTimeNs;

        Decision(boolean renderImmediate, long presentationTimeNs) {
            this.renderImmediate = renderImmediate;
            this.presentationTimeNs = presentationTimeNs;
        }
    }

    private final Decision reusableDecision = new Decision(false, 0L);
    private long framePeriodNs;
    private long lastArrivalNs = 0L;
    private double ewmaDecodeNs = 0.0;
    private double ewmaJitterNs = 0.0;
    private boolean hasDecodeSample = false;
    private boolean hasJitterSample = false;

    FramePacingController(int targetFps) {
        updateTargetFps(targetFps);
    }

    synchronized void updateTargetFps(int targetFps) {
        int clamped = Math.max(20, Math.min(240, targetFps));
        this.framePeriodNs = 1_000_000_000L / clamped;
    }

    synchronized void reset() {
        lastArrivalNs = 0L;
        ewmaDecodeNs = 0.0;
        ewmaJitterNs = 0.0;
        hasDecodeSample = false;
        hasJitterSample = false;
    }

    private Decision setDecision(boolean renderImmediate, long presentationTimeNs) {
        reusableDecision.renderImmediate = renderImmediate;
        reusableDecision.presentationTimeNs = presentationTimeNs;
        return reusableDecision;
    }

    synchronized Decision decide(int pacingMode, long nowNs, long decodeDurationNs, int droppedBacklogCount) {
        if (pacingMode == PreferenceConfiguration.FRAME_PACING_RAW) {
            // Pass a monotonic timestamp slightly in the past (NEVER releaseOutputBuffer(idx, true),
            // which disables SurfaceFlinger duplicate-frame dropping and degrades into FIFO queueing).
            return setDecision(true, Math.max(1L, nowNs - 1_000_000L));
        }

        if (pacingMode == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                pacingMode == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            return setDecision(false, 0L);
        }

        if (pacingMode != PreferenceConfiguration.FRAME_PACING_ULTRA_LOW_LATENCY) {
            return setDecision(false, nowNs);
        }

        // Update EWMA decode time (ignore negative / >200 ms outliers)
        if (decodeDurationNs >= 0L && decodeDurationNs < 200_000_000L) {
            if (!hasDecodeSample) {
                ewmaDecodeNs = decodeDurationNs;
                hasDecodeSample = true;
            } else {
                ewmaDecodeNs = (EWMA_ALPHA * decodeDurationNs) + ((1.0 - EWMA_ALPHA) * ewmaDecodeNs);
            }
        }

        // Update EWMA inter-arrival jitter relative to ideal framePeriodNs
        if (lastArrivalNs != 0L && nowNs > lastArrivalNs) {
            long intervalNs = nowNs - lastArrivalNs;
            if (intervalNs < framePeriodNs * 4L) {
                long jitterNs = Math.abs(intervalNs - framePeriodNs);
                if (!hasJitterSample) {
                    ewmaJitterNs = jitterNs;
                    hasJitterSample = true;
                } else {
                    ewmaJitterNs = (EWMA_ALPHA * jitterNs) + ((1.0 - EWMA_ALPHA) * ewmaJitterNs);
                }
            }
        }
        lastArrivalNs = nowNs;

        // If stale frames were drained or decode+jitter approaches 75% of the frame budget,
        // warp immediately with a past-shifted timestamp (preserving SurfaceFlinger duplicate-frame drop).
        long budgetThresholdNs = (framePeriodNs * 3L) / 4L;
        if (droppedBacklogCount > 0 || (ewmaDecodeNs + ewmaJitterNs) >= budgetThresholdNs) {
            return setDecision(true, Math.max(1L, nowNs - MAX_WARP_BACKSHIFT_NS));
        }

        // Steady low-jitter stream: apply a tiny adaptive past-shift (0..2 ms) so SurfaceFlinger
        // latches on the very next VSync without ever pushing desiredPresentTime into the future.
        long maxShift = Math.min(MAX_WARP_BACKSHIFT_NS, framePeriodNs / 8L);
        long adaptiveBackshift = Math.min(maxShift, (long) (ewmaJitterNs * 0.5));
        return setDecision(false, Math.max(1L, nowNs - Math.max(0L, adaptiveBackshift)));
    }

    synchronized long getEwmaDecodeNs() {
        return (long) ewmaDecodeNs;
    }

    synchronized long getEwmaJitterNs() {
        return (long) ewmaJitterNs;
    }
}
