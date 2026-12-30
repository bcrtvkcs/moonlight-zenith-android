package com.limelight.binding.input.touch;

import android.view.Choreographer;

/**
 * VSync-locked inertial (momentum) vertical scroll engine for Touchpad two-finger scrolling.
 *
 * Features:
 * - Zero-allocation ring buffer velocity estimator over [tUp - 95 ms, tUp - 12 ms] to eliminate
 *   asymmetric two-finger lift-off deceleration artifacts while honoring a 75 ms stale-hold guard.
 * - Refresh-rate-independent continuous exponential viscous decay driven by {@link Choreographer}
 *   with fractional sub-unit remainder accumulation.
 * - Pure {@link Physics} inner class keeps all math 100% testable in JVM unit tests.
 */
public final class ScrollMomentumController {

    public interface ScrollSink {
        void onHighResScroll(short deltaUnits);
    }

    public static final class Physics {
        static final int SAMPLE_CAPACITY = 16;
        static final long VELOCITY_WINDOW_MS = 95L;
        static final long LIFTOFF_GUARD_MS = 12L;
        static final long STALE_HOLD_MS = 75L;

        // Viscous decay rate (1/s): gives ~0.6 - 1.3 s natural coasting regardless of display Hz
        static final double FRICTION_LAMBDA = 4.2;
        static final double MIN_LAUNCH_VELOCITY = 140.0; // high-res scroll units / sec
        static final double MAX_VELOCITY = 14000.0;
        static final double STOP_VELOCITY = 18.0;
        static final double MAX_STEP_DT_SEC = 0.050;

        private final long[] sampleTimesMs = new long[SAMPLE_CAPACITY];
        private final float[] sampleUnits = new float[SAMPLE_CAPACITY];
        private int sampleHead = 0;
        private int sampleCount = 0;
        private long lastSampleTimeMs = Long.MIN_VALUE;

        private double velocityUnitsPerSec = 0.0;
        private double fractionalRemainder = 0.0;
        private boolean active = false;

        public void resetSamples() {
            sampleHead = 0;
            sampleCount = 0;
            lastSampleTimeMs = Long.MIN_VALUE;
        }

        public void recordSample(long eventTimeMs, float scrollUnits) {
            if (scrollUnits == 0f) {
                return;
            }
            sampleTimesMs[sampleHead] = eventTimeMs;
            sampleUnits[sampleHead] = scrollUnits;
            sampleHead = (sampleHead + 1) % SAMPLE_CAPACITY;
            if (sampleCount < SAMPLE_CAPACITY) {
                sampleCount++;
            }
            lastSampleTimeMs = eventTimeMs;
        }

        public double computeReleaseVelocity(long releaseTimeMs) {
            if (sampleCount == 0 || lastSampleTimeMs == Long.MIN_VALUE) {
                return 0.0;
            }
            // If fingers stopped moving and rested before lifting, never coast
            if (releaseTimeMs - lastSampleTimeMs > STALE_HOLD_MS) {
                return 0.0;
            }

            long windowStartMs = releaseTimeMs - VELOCITY_WINDOW_MS;
            long windowEndMs = releaseTimeMs - LIFTOFF_GUARD_MS;

            double v = integrateWindow(windowStartMs, windowEndMs);
            if (v == 0.0) {
                // Very brief flick where all samples fell inside the final 12 ms
                v = integrateWindow(windowStartMs, releaseTimeMs);
            }

            if (Math.abs(v) < MIN_LAUNCH_VELOCITY) {
                return 0.0;
            }
            if (v > MAX_VELOCITY) {
                v = MAX_VELOCITY;
            } else if (v < -MAX_VELOCITY) {
                v = -MAX_VELOCITY;
            }
            return v;
        }

        private double integrateWindow(long windowStartMs, long windowEndMs) {
            double totalUnits = 0.0;
            long earliestMs = Long.MAX_VALUE;
            long latestMs = Long.MIN_VALUE;
            int matched = 0;

            for (int i = 0; i < sampleCount; i++) {
                int idx = (sampleHead - 1 - i + SAMPLE_CAPACITY) % SAMPLE_CAPACITY;
                long t = sampleTimesMs[idx];
                if (t < windowStartMs) {
                    break;
                }
                if (t <= windowEndMs) {
                    totalUnits += sampleUnits[idx];
                    if (t < earliestMs) earliestMs = t;
                    if (t > latestMs) latestMs = t;
                    matched++;
                }
            }

            if (matched == 0 || totalUnits == 0.0) {
                return 0.0;
            }
            // Use the actual span plus one nominal frame (~12 ms) to avoid dividing a single
            // sample by 0 while staying faithful to fast multi-sample flicks.
            double spanSec = Math.max((latestMs - earliestMs) + 12.0, 16.0) / 1000.0;
            return totalUnits / spanSec;
        }

        public boolean startFling(long releaseTimeMs) {
            double v0 = computeReleaseVelocity(releaseTimeMs);
            resetSamples();
            if (v0 == 0.0) {
                cancel();
                return false;
            }
            velocityUnitsPerSec = v0;
            fractionalRemainder = 0.0;
            active = true;
            return true;
        }

        /**
         * Advances the exponential decay model by {@code dtNs} nanoseconds and returns the
         * signed high-resolution scroll units to emit on this VSync frame.
         */
        public short step(long dtNs) {
            if (!active) {
                return 0;
            }
            double dtSec = dtNs / 1_000_000_000.0;
            if (dtSec <= 0.0) {
                return 0;
            }
            if (dtSec > MAX_STEP_DT_SEC) {
                dtSec = MAX_STEP_DT_SEC;
            }

            double decay = Math.exp(-FRICTION_LAMBDA * dtSec);
            double nextVelocity = velocityUnitsPerSec * decay;
            double delta = (velocityUnitsPerSec - nextVelocity) / FRICTION_LAMBDA;
            velocityUnitsPerSec = nextVelocity;

            fractionalRemainder += delta;
            int emit = (int) fractionalRemainder;
            fractionalRemainder -= emit;

            if (Math.abs(velocityUnitsPerSec) < STOP_VELOCITY) {
                active = false;
                velocityUnitsPerSec = 0.0;
                fractionalRemainder = 0.0;
            }

            if (emit > Short.MAX_VALUE) {
                emit = Short.MAX_VALUE;
            } else if (emit < Short.MIN_VALUE) {
                emit = Short.MIN_VALUE;
            }
            return (short) emit;
        }

        public void cancel() {
            active = false;
            velocityUnitsPerSec = 0.0;
            fractionalRemainder = 0.0;
        }

        public boolean isActive() {
            return active;
        }

        public double getVelocityUnitsPerSec() {
            return velocityUnitsPerSec;
        }
    }

    private final Physics physics = new Physics();
    private final ScrollSink sink;
    private long lastFrameTimeNs = 0L;
    private boolean frameCallbackPosted = false;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            frameCallbackPosted = false;
            if (!physics.isActive()) {
                return;
            }
            long dtNs = (lastFrameTimeNs > 0L) ? (frameTimeNanos - lastFrameTimeNs) : 16_666_667L;
            lastFrameTimeNs = frameTimeNanos;

            short emit = physics.step(dtNs);
            if (emit != 0 && sink != null) {
                sink.onHighResScroll(emit);
            }
            if (physics.isActive()) {
                postNextFrame();
            }
        }
    };

    public ScrollMomentumController(ScrollSink sink) {
        this.sink = sink;
    }

    public void resetSamples() {
        physics.resetSamples();
    }

    public void recordSample(long eventTimeMs, float scrollUnits) {
        physics.recordSample(eventTimeMs, scrollUnits);
    }

    public boolean startFling(long releaseTimeMs) {
        if (!physics.startFling(releaseTimeMs)) {
            cancelFrameCallback();
            return false;
        }
        lastFrameTimeNs = 0L;
        postNextFrame();
        return true;
    }

    public void cancel() {
        physics.cancel();
        cancelFrameCallback();
    }

    public boolean isActive() {
        return physics.isActive();
    }

    private void postNextFrame() {
        if (!frameCallbackPosted) {
            frameCallbackPosted = true;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
    }

    private void cancelFrameCallback() {
        if (frameCallbackPosted) {
            frameCallbackPosted = false;
            Choreographer.getInstance().removeFrameCallback(frameCallback);
        }
        lastFrameTimeNs = 0L;
    }
}
