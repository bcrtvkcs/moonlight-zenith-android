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
    static final long MAX_WARP_LEAD_NS = 2_000_000L; // 2.0 ms max lead window

    static final class Decision {
        final boolean renderImmediate;
        final long presentationTimeNs;

        Decision(boolean renderImmediate, long presentationTimeNs) {
            this.renderImmediate = renderImmediate;
            this.presentationTimeNs = presentationTimeNs;
        }
    }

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

    synchronized Decision decide(int pacingMode, long nowNs, long decodeDurationNs, int droppedBacklogCount) {
        if (pacingMode == PreferenceConfiguration.FRAME_PACING_RAW) {
            return new Decision(true, 0L);
        }

        if (pacingMode == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                pacingMode == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            return new Decision(false, 0L);
        }

        if (pacingMode != PreferenceConfiguration.FRAME_PACING_ULTRA_LOW_LATENCY) {
            return new Decision(false, nowNs);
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
        // warp immediately to eliminate queued latency on the very next scanout.
        long budgetThresholdNs = (framePeriodNs * 3L) / 4L;
        if (droppedBacklogCount > 0 || (ewmaDecodeNs + ewmaJitterNs) >= budgetThresholdNs) {
            return new Decision(true, 0L);
        }

        // Steady low-jitter stream: apply a tiny adaptive Warp lead (0..2 ms) so SurfaceFlinger
        // latches consistently without slipping a full VSync period.
        long maxLead = Math.min(MAX_WARP_LEAD_NS, framePeriodNs / 8L);
        long adaptiveLead = Math.min(maxLead, (long) (ewmaJitterNs * 0.5));
        return new Decision(false, nowNs + Math.max(0L, adaptiveLead));
    }

    synchronized long getEwmaDecodeNs() {
        return (long) ewmaDecodeNs;
    }

    synchronized long getEwmaJitterNs() {
        return (long) ewmaJitterNs;
    }
}
