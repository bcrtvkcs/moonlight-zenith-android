package com.limelight.binding.video;

import android.content.Context;
import android.os.Build;
import android.os.PerformanceHintManager;

import com.limelight.LimeLog;

import java.util.Arrays;

/**
 * Lightweight Android 12+ (API 31+) ADPF PerformanceHintManager wrapper.
 * Reports real video decoding work durations for the decoder/choreographer threads
 * so the system PowerHAL maintains steady clocks without aggressive ramp-down lag.
 */
public class AdpfHintHelper {

    static final long MIN_TARGET_WORK_DURATION_NS = 1_000_000L;   // 1 ms
    static final long MAX_TARGET_WORK_DURATION_NS = 50_000_000L;  // 50 ms
    static final long MIN_ACTUAL_WORK_DURATION_NS = 100_000L;     // 0.1 ms

    private final Context context;
    private final boolean enabled;
    private final Object lock = new Object();

    private long targetWorkDurationNs;
    private int[] registeredTids = new int[0];
    private PerformanceHintManager.Session session;
    private boolean closed = false;
    private boolean unavailable = false;

    public AdpfHintHelper(Context context, int targetFps, boolean enabled) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.enabled = enabled;
        this.targetWorkDurationNs = computeTargetWorkDurationNanos(targetFps);
    }

    public static boolean isSupported(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return false;
        }
        try {
            return context.getSystemService(PerformanceHintManager.class) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static long computeTargetWorkDurationNanos(int targetFps) {
        int clampedFps = Math.max(20, Math.min(240, targetFps));
        long targetNs = 1_000_000_000L / clampedFps;
        return Math.max(MIN_TARGET_WORK_DURATION_NS, Math.min(MAX_TARGET_WORK_DURATION_NS, targetNs));
    }

    static long clampWorkDurationNanos(long actualWorkDurationNanos, long targetWorkDurationNanos) {
        long safeTarget = Math.max(MIN_TARGET_WORK_DURATION_NS, targetWorkDurationNanos);
        long maxAllowed = safeTarget * 4L;
        if (actualWorkDurationNanos <= 0L) {
            return MIN_ACTUAL_WORK_DURATION_NS;
        }
        return Math.max(MIN_ACTUAL_WORK_DURATION_NS, Math.min(maxAllowed, actualWorkDurationNanos));
    }

    public void registerThread(int tid) {
        if (!enabled || tid <= 0 || context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        synchronized (lock) {
            if (closed || unavailable) {
                return;
            }
            for (int existing : registeredTids) {
                if (existing == tid) {
                    return;
                }
            }
            int[] nextTids = Arrays.copyOf(registeredTids, registeredTids.length + 1);
            nextTids[registeredTids.length] = tid;
            registeredTids = nextTids;
            if (session != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    session.setThreads(registeredTids);
                    return;
                } catch (Throwable t) {
                    LimeLog.warning("ADPF setThreads failed, recreating session: " + t.getMessage());
                }
            }
            recreateSessionLocked();
        }
    }

    public void reportWorkDurationNanos(long actualWorkDurationNanos) {
        if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        synchronized (lock) {
            if (closed || unavailable || session == null) {
                return;
            }
            long clamped = clampWorkDurationNanos(actualWorkDurationNanos, targetWorkDurationNs);
            try {
                session.reportActualWorkDuration(clamped);
            } catch (Throwable t) {
                LimeLog.warning("ADPF reportActualWorkDuration failed: " + t.getMessage());
                closeSessionLocked();
                unavailable = true;
            }
        }
    }

    public void updateTargetFps(int targetFps) {
        long newTarget = computeTargetWorkDurationNanos(targetFps);
        synchronized (lock) {
            if (newTarget == targetWorkDurationNs) {
                return;
            }
            targetWorkDurationNs = newTarget;
            if (!closed && !unavailable && session != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    session.updateTargetWorkDuration(targetWorkDurationNs);
                } catch (Throwable t) {
                    LimeLog.warning("ADPF updateTargetWorkDuration failed: " + t.getMessage());
                }
            }
        }
    }

    public boolean isSessionActive() {
        synchronized (lock) {
            return !closed && !unavailable && session != null;
        }
    }

    public void close() {
        synchronized (lock) {
            closed = true;
            closeSessionLocked();
            registeredTids = new int[0];
        }
    }

    private void recreateSessionLocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || registeredTids.length == 0) {
            return;
        }
        closeSessionLocked();
        try {
            PerformanceHintManager manager = context.getSystemService(PerformanceHintManager.class);
            if (manager == null) {
                unavailable = true;
                return;
            }
            session = manager.createHintSession(registeredTids, targetWorkDurationNs);
            if (session == null) {
                LimeLog.info("ADPF PerformanceHintManager returned null session on this device");
                unavailable = true;
            } else {
                LimeLog.info("ADPF PerformanceHint session active for " + registeredTids.length +
                        " thread(s), target=" + (targetWorkDurationNs / 1_000_000.0) + " ms");
            }
        } catch (Throwable t) {
            LimeLog.warning("ADPF createHintSession failed: " + t.getMessage());
            closeSessionLocked();
            unavailable = true;
        }
    }

    private void closeSessionLocked() {
        if (session != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                session.close();
            } catch (Throwable ignored) {
            }
            session = null;
        }
    }
}
