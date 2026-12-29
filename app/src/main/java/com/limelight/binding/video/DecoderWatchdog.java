package com.limelight.binding.video;

/**
 * Pure stall detector for hardware video decoders (e.g., HEVC/AV1/MediaTek/Realtek freezes).
 * Triggers a flush on the first detected stall and escalates to a full decoder restart on
 * consecutive stalls while input frames are actively arriving from the host.
 */
class DecoderWatchdog {

    static final long DEFAULT_STALL_TIMEOUT_NS = 2_000_000_000L;   // 2.0 s without output
    static final long DEFAULT_ACTIVE_INPUT_WINDOW_NS = 500_000_000L; // input arrived within 0.5 s
    static final int DEFAULT_MIN_PENDING_FRAMES = 4;
    static final long DEFAULT_RECOVERY_COOLDOWN_NS = 4_000_000_000L; // 4.0 s between recoveries
    static final int DEFAULT_MAX_RECOVERIES = 5;

    enum Action {
        NONE,
        FLUSH,
        RESTART
    }

    private final long stallTimeoutNs;
    private final long activeInputWindowNs;
    private final int minPendingFrames;
    private final long recoveryCooldownNs;
    private final int maxRecoveries;

    private long lastInputNs;
    private long lastOutputNs;
    private long lastRecoveryNs;
    private int framesSinceLastOutput;
    private int consecutiveStalls;
    private int totalRecoveries;

    DecoderWatchdog() {
        this(DEFAULT_STALL_TIMEOUT_NS, DEFAULT_ACTIVE_INPUT_WINDOW_NS,
                DEFAULT_MIN_PENDING_FRAMES, DEFAULT_RECOVERY_COOLDOWN_NS, DEFAULT_MAX_RECOVERIES);
    }

    DecoderWatchdog(long stallTimeoutNs, long activeInputWindowNs, int minPendingFrames,
                    long recoveryCooldownNs, int maxRecoveries) {
        this.stallTimeoutNs = stallTimeoutNs;
        this.activeInputWindowNs = activeInputWindowNs;
        this.minPendingFrames = minPendingFrames;
        this.recoveryCooldownNs = recoveryCooldownNs;
        this.maxRecoveries = maxRecoveries;
    }

    synchronized void onInputFrameSubmitted(long nowNs) {
        if (lastOutputNs == 0L) {
            lastOutputNs = nowNs;
        }
        lastInputNs = nowNs;
        framesSinceLastOutput++;
    }

    /**
     * Records active input pressure when the input thread is waiting for a free
     * MediaCodec input buffer while a stalled decoder holds all buffers.
     */
    synchronized void onInputActivity(long nowNs) {
        if (lastOutputNs == 0L) {
            lastOutputNs = nowNs;
        }
        lastInputNs = nowNs;
    }

    synchronized void onOutputFrameDequeued(long nowNs) {
        lastOutputNs = nowNs;
        framesSinceLastOutput = 0;
        consecutiveStalls = 0;
    }

    synchronized void onRecoveryStarted(long nowNs) {
        lastOutputNs = nowNs;
        lastRecoveryNs = nowNs;
        framesSinceLastOutput = 0;
    }

    /**
     * Explicit escalation hook when the input thread times out waiting for a free input buffer
     * because the decoder holds all buffers (e.g. wedged MediaCodec in async/sync mode).
     * Escalates cleanly from FLUSH -> RESTART across consecutive starvation timeouts.
     */
    synchronized Action onInputStarvationTimeout(long nowNs) {
        if (totalRecoveries >= maxRecoveries) {
            return Action.NONE;
        }
        totalRecoveries++;
        consecutiveStalls++;
        lastRecoveryNs = nowNs;
        lastOutputNs = nowNs;
        framesSinceLastOutput = 0;
        return consecutiveStalls == 1 ? Action.FLUSH : Action.RESTART;
    }

    synchronized Action evaluate(long nowNs, boolean foreground, boolean stopping) {
        if (stopping || !foreground) {
            return Action.NONE;
        }
        if (totalRecoveries >= maxRecoveries) {
            return Action.NONE;
        }
        if (lastInputNs == 0L || lastOutputNs == 0L) {
            return Action.NONE;
        }
        if (framesSinceLastOutput < minPendingFrames) {
            return Action.NONE;
        }
        // Only treat as a decoder stall if frames are actively arriving from the host
        if ((nowNs - lastInputNs) > activeInputWindowNs) {
            return Action.NONE;
        }
        if ((nowNs - lastOutputNs) < stallTimeoutNs) {
            return Action.NONE;
        }
        if (lastRecoveryNs != 0L && (nowNs - lastRecoveryNs) < recoveryCooldownNs) {
            return Action.NONE;
        }

        totalRecoveries++;
        consecutiveStalls++;
        lastRecoveryNs = nowNs;
        lastOutputNs = nowNs;
        framesSinceLastOutput = 0;
        return consecutiveStalls == 1 ? Action.FLUSH : Action.RESTART;
    }

    synchronized int getTotalRecoveries() {
        return totalRecoveries;
    }
}
