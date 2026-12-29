package com.limelight.binding.video;

import android.app.Activity;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.view.Choreographer;

import androidx.annotation.NonNull;

import com.limelight.LimeLog;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.UiHelper;

import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Experimental asynchronous MediaCodec.Callback video decoder renderer.
 *
 * Keeps the battle-tested synchronous MediaCodecDecoderRenderer completely untouched as default,
 * while enabling kernel-driven event callbacks (zero polling loops) for users who opt in under
 * Advanced Settings. Uses a dedicated high-priority callback HandlerThread, generation-tagged
 * input slots, and serialized recovery with automatic IDR re-request.
 */
public class AsyncMediaCodecDecoderRenderer extends MediaCodecDecoderRenderer {

    private static final int ASYNC_RECOVERY_NONE = 0;
    private static final int ASYNC_RECOVERY_FLUSH = 1;
    private static final int ASYNC_RECOVERY_RESTART = 2;
    private static final int ASYNC_RECOVERY_RESET = 3;
    private static final int ASYNC_MAX_RECOVERY_ATTEMPTS = 8;
    private static final long WATCHDOG_INTERVAL_MS = 500L;

    private static final class InputBufferSlot {
        final int index;
        final int generation;

        InputBufferSlot(int index, int generation) {
            this.index = index;
            this.generation = generation;
        }
    }

    private final Object asyncCodecLock = new Object();
    private final LinkedBlockingQueue<InputBufferSlot> availableInputs = new LinkedBlockingQueue<>();
    private final AtomicInteger codecGeneration = new AtomicInteger(0);
    private final AtomicInteger asyncRecoveryType = new AtomicInteger(ASYNC_RECOVERY_NONE);
    private int asyncRecoveryAttempts = 0;

    private HandlerThread asyncCallbackThread;
    private Handler asyncCallbackHandler;
    private volatile boolean callbackThreadRegisteredForAdpf = false;

    private final Runnable watchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (stopping) {
                return;
            }
            DecoderWatchdog.Action action = decoderWatchdog.evaluate(System.nanoTime(), foreground, stopping);
            if (action == DecoderWatchdog.Action.FLUSH) {
                if (asyncRecoveryType.compareAndSet(ASYNC_RECOVERY_NONE, ASYNC_RECOVERY_FLUSH)) {
                    LimeLog.warning("Async decoder watchdog detected stall; scheduling flush (recovery #" +
                            decoderWatchdog.getTotalRecoveries() + ")");
                }
            } else if (action == DecoderWatchdog.Action.RESTART) {
                if (asyncRecoveryType.compareAndSet(ASYNC_RECOVERY_NONE, ASYNC_RECOVERY_RESTART) ||
                        asyncRecoveryType.compareAndSet(ASYNC_RECOVERY_FLUSH, ASYNC_RECOVERY_RESTART)) {
                    LimeLog.warning("Async decoder watchdog detected persistent stall; scheduling restart (recovery #" +
                            decoderWatchdog.getTotalRecoveries() + ")");
                }
            }
            Handler h = asyncCallbackHandler;
            if (h != null && !stopping) {
                h.postDelayed(this, WATCHDOG_INTERVAL_MS);
            }
        }
    };

    private final MediaCodec.Callback asyncCallback = new MediaCodec.Callback() {
        @Override
        public void onInputBufferAvailable(@NonNull MediaCodec codec, int index) {
            if (stopping) {
                return;
            }
            if (!callbackThreadRegisteredForAdpf) {
                callbackThreadRegisteredForAdpf = true;
                adpfHintHelper.registerThread(Process.myTid());
            }
            if (codec != videoDecoder || asyncRecoveryType.get() != ASYNC_RECOVERY_NONE) {
                return;
            }
            availableInputs.offer(new InputBufferSlot(index, codecGeneration.get()));
        }

        @Override
        public void onOutputBufferAvailable(@NonNull MediaCodec codec, int index, @NonNull MediaCodec.BufferInfo info) {
            if (stopping) {
                return;
            }
            if (!callbackThreadRegisteredForAdpf) {
                callbackThreadRegisteredForAdpf = true;
                adpfHintHelper.registerThread(Process.myTid());
            }

            synchronized (asyncCodecLock) {
                if (stopping || codec != videoDecoder || asyncRecoveryType.get() != ASYNC_RECOVERY_NONE) {
                    return;
                }

                long decodeDoneNs = System.nanoTime();
                long presentationTimeUs = info.presentationTimeUs;
                numFramesOut++;
                decoderWatchdog.onOutputFrameDequeued(decodeDoneNs);
                long decodeTimeUs = computeDecodeTimeUs(presentationTimeUs, decodeDoneNs);

                try {
                    if (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED) {
                        if (outputBufferQueue.size() == OUTPUT_BUFFER_QUEUE_LIMIT) {
                            QueuedOutputBuffer oldest = outputBufferQueue.poll();
                            if (oldest != null) {
                                codec.releaseOutputBuffer(oldest.index, false);
                            }
                        }
                        outputBufferQueue.add(new QueuedOutputBuffer(index, presentationTimeUs));
                    } else {
                        presentOutputBuffer(index, presentationTimeUs, decodeDoneNs, decodeTimeUs, 0);
                    }
                    recordDecodedFrameTiming(presentationTimeUs, decodeDoneNs, decodeTimeUs);
                } catch (IllegalStateException e) {
                    scheduleAsyncRecoveryForException(e);
                }
            }
        }

        @Override
        public void onError(@NonNull MediaCodec codec, @NonNull MediaCodec.CodecException e) {
            if (stopping || codec != videoDecoder) {
                return;
            }
            if (e.isTransient()) {
                LimeLog.warning("Async MediaCodec transient error: " + e.getDiagnosticInfo());
                return;
            }
            LimeLog.severe("Async MediaCodec error: " + e.getDiagnosticInfo());
            scheduleAsyncRecoveryForException(e);
        }

        @Override
        public void onOutputFormatChanged(@NonNull MediaCodec codec, @NonNull MediaFormat format) {
            if (codec != videoDecoder) {
                return;
            }
            outputFormat = format;
            LimeLog.info("Async output format changed: " + format);
        }
    };

    public AsyncMediaCodecDecoderRenderer(Activity activity, PreferenceConfiguration prefs,
                                          CrashListener crashListener, int consecutiveCrashCount,
                                          boolean meteredData, boolean requestedHdr,
                                          String glRenderer, PerfOverlayListener perfListener) {
        super(activity, prefs, crashListener, consecutiveCrashCount, meteredData, requestedHdr, glRenderer, perfListener);
        LimeLog.info("Using experimental AsyncMediaCodecDecoderRenderer");
    }

    private void ensureCallbackThread() {
        if (asyncCallbackThread == null) {
            asyncCallbackThread = new HandlerThread(
                    "Video - Async MediaCodec", Process.THREAD_PRIORITY_URGENT_DISPLAY);
            asyncCallbackThread.start();
            asyncCallbackHandler = new Handler(asyncCallbackThread.getLooper());
        }
    }

    @Override
    protected void onBeforeConfigureDecoder(MediaCodec decoder) {
        ensureCallbackThread();
        availableInputs.clear();
        codecGeneration.incrementAndGet();
        decoder.setCallback(asyncCallback, asyncCallbackHandler);
    }

    @Override
    public void start() {
        ensureCallbackThread();
        startChoreographerThread();
        Handler h = asyncCallbackHandler;
        if (h != null && !stopping) {
            h.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS);
        }
    }

    @Override
    public void switchOutputSurfaceLive(Surface surface) {
        this.outputSurfaceOverride = surface;
        synchronized (asyncCodecLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && videoDecoder != null && surface != null && surface.isValid()) {
                try {
                    videoDecoder.setOutputSurface(surface);
                    LimeLog.info("AsyncMediaCodec switched output surface live");
                } catch (Exception e) {
                    LimeLog.warning("AsyncMediaCodec live setOutputSurface failed; scheduling restart: " + e.getMessage());
                    promoteRecovery(ASYNC_RECOVERY_RESTART);
                }
            }
        }
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (stopping) {
            return;
        }

        // Read VSync offset OUTSIDE asyncCodecLock so Binder IPC never stalls codec callbacks
        long appVsyncOffsetNs = 0L;
        try {
            appVsyncOffsetNs = UiHelper.getDisplay(activity).getAppVsyncOffsetNanos();
        } catch (Throwable ignored) {
        }
        long adjustedFrameTimeNs = frameTimeNanos - appVsyncOffsetNs;

        synchronized (asyncCodecLock) {
            if (stopping || videoDecoder == null) {
                return;
            }
            if (asyncRecoveryType.get() != ASYNC_RECOVERY_NONE) {
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }

            long actualFrameTimeDeltaNs = adjustedFrameTimeNs - lastRenderedFrameTimeNanos;
            long expectedFrameTimeDeltaNs = 800000000L / Math.max(1, refreshRate);
            if (actualFrameTimeDeltaNs >= expectedFrameTimeDeltaNs) {
                QueuedOutputBuffer nextOutputBuffer = outputBufferQueue.poll();
                if (nextOutputBuffer != null) {
                    try {
                        videoDecoder.releaseOutputBuffer(nextOutputBuffer.index, adjustedFrameTimeNs);
                        lastRenderedFrameTimeNanos = adjustedFrameTimeNs;
                        activeWindowVideoStats.recordFrameRendered();
                        recordFramePresented(nextOutputBuffer.presentationTimeUs, System.nanoTime());
                    } catch (IllegalStateException ignored) {
                        try {
                            videoDecoder.releaseOutputBuffer(nextOutputBuffer.index, false);
                        } catch (IllegalStateException e) {
                            // Never invoke super.doFrame()'s synchronous CR_FLAG_* barrier (deadlocks in async mode)
                            scheduleAsyncRecoveryForException(e);
                        }
                    }
                }
            }
        }

        if (!stopping) {
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    public void prepareForStop() {
        stopping = true;
        availableInputs.clear();
        Handler h = asyncCallbackHandler;
        if (h != null) {
            h.removeCallbacks(watchdogRunnable);
        }
        if (choreographerHandler != null) {
            choreographerHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (choreographerHandlerThread != null) {
                        choreographerHandlerThread.quit();
                    }
                    Choreographer.getInstance().removeFrameCallback(AsyncMediaCodecDecoderRenderer.this);
                }
            });
        }
    }

    @Override
    public void stop() {
        prepareForStop();

        if (choreographerHandlerThread != null) {
            try {
                choreographerHandlerThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        adpfHintHelper.close();
    }

    @Override
    public void cleanup() {
        adpfHintHelper.close();
        synchronized (asyncCodecLock) {
            availableInputs.clear();
            outputBufferQueue.clear();
            if (videoDecoder != null) {
                try {
                    videoDecoder.stop();
                } catch (Exception ignored) {
                }
                videoDecoder.release();
                videoDecoder = null;
            }
        }

        // Quit callback thread AFTER videoDecoder.stop()/release() completes
        if (asyncCallbackThread != null) {
            asyncCallbackThread.quitSafely();
            try {
                asyncCallbackThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            asyncCallbackThread = null;
            asyncCallbackHandler = null;
        }

        super.cleanup();
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            boolean bypassVulkanForHdr = false;
            synchronized (hdrMetadataLock) {
                if (currentHdrMetadata != null && (!enabled || hdrMetadata == null)) {
                    currentHdrMetadata = null;
                } else if (enabled && hdrMetadata != null && !Arrays.equals(currentHdrMetadata, hdrMetadata)) {
                    currentHdrMetadata = hdrMetadata.clone();
                    if (outputSurfaceOverride != null) {
                        outputSurfaceOverride = null;
                        bypassVulkanForHdr = true;
                    }
                } else {
                    return;
                }
            }
            if (bypassVulkanForHdr) {
                LimeLog.info("AsyncMediaCodec mid-stream HDR10 enabled; bypassing 8-bit Vulkan surface override");
                Runnable listener = hdrVulkanBypassListener;
                if (listener != null) {
                    listener.run();
                }
            }
            asyncRecoveryAttempts = 0;
            if (!asyncRecoveryType.compareAndSet(ASYNC_RECOVERY_NONE, ASYNC_RECOVERY_RESTART)) {
                asyncRecoveryType.compareAndSet(ASYNC_RECOVERY_FLUSH, ASYNC_RECOVERY_RESTART);
            }
        }
    }

    private void scheduleAsyncRecoveryForException(IllegalStateException e) {
        if (stopping) {
            return;
        }
        if (e instanceof MediaCodec.CodecException) {
            MediaCodec.CodecException ce = (MediaCodec.CodecException) e;
            if (ce.isTransient()) {
                return;
            }
            int target = ce.isRecoverable() ? ASYNC_RECOVERY_RESTART : ASYNC_RECOVERY_RESET;
            promoteRecovery(target);
        } else {
            promoteRecovery(ASYNC_RECOVERY_RESET);
        }
    }

    private void promoteRecovery(int target) {
        while (true) {
            int current = asyncRecoveryType.get();
            if (current >= target) {
                return;
            }
            if (asyncRecoveryType.compareAndSet(current, target)) {
                return;
            }
        }
    }

    private boolean performAsyncRecoveryIfRequired() {
        int recovery = asyncRecoveryType.get();
        if (recovery == ASYNC_RECOVERY_NONE) {
            return false;
        }

        synchronized (asyncCodecLock) {
            recovery = asyncRecoveryType.get();
            if (recovery == ASYNC_RECOVERY_NONE || stopping || videoDecoder == null) {
                return false;
            }

            codecGeneration.incrementAndGet();
            availableInputs.clear();
            outputBufferQueue.clear();
            lastPresentedFrameNs = 0;
            framePacingController.reset();
            decoderWatchdog.onRecoveryStarted(System.nanoTime());

            if (recovery == ASYNC_RECOVERY_FLUSH) {
                LimeLog.warning("AsyncMediaCodec: flushing decoder");
                try {
                    videoDecoder.flush();
                    // Per Android MediaCodec async contract, start() must be called after flush()
                    videoDecoder.start();
                    asyncRecoveryType.set(ASYNC_RECOVERY_NONE);
                    return true;
                } catch (IllegalStateException e) {
                    LimeLog.warning("AsyncMediaCodec flush failed, escalating to restart: " + e.getMessage());
                    recovery = ASYNC_RECOVERY_RESTART;
                }
            }

            asyncRecoveryAttempts++;
            if (asyncRecoveryAttempts > ASYNC_MAX_RECOVERY_ATTEMPTS) {
                IllegalStateException fatal = new IllegalStateException("Async MediaCodec exceeded max recovery attempts");
                if (!reportedCrash) {
                    reportedCrash = true;
                    crashListener.notifyCrash(fatal);
                }
                throw new RendererException(this, fatal);
            }

            if (recovery == ASYNC_RECOVERY_RESTART) {
                LimeLog.warning("AsyncMediaCodec: restarting decoder (attempt " + asyncRecoveryAttempts + ")");
                try {
                    videoDecoder.stop();
                    configureAndStartDecoder(configuredFormat);
                    asyncRecoveryType.set(ASYNC_RECOVERY_NONE);
                    return true;
                } catch (IllegalArgumentException e) {
                    stopping = true;
                    asyncRecoveryType.set(ASYNC_RECOVERY_NONE);
                    return true;
                } catch (IllegalStateException e) {
                    LimeLog.warning("AsyncMediaCodec restart failed, escalating to reset: " + e.getMessage());
                    recovery = ASYNC_RECOVERY_RESET;
                }
            }

            if (recovery == ASYNC_RECOVERY_RESET) {
                LimeLog.warning("AsyncMediaCodec: resetting decoder (attempt " + asyncRecoveryAttempts + ")");
                try {
                    videoDecoder.reset();
                    configureAndStartDecoder(configuredFormat);
                    asyncRecoveryType.set(ASYNC_RECOVERY_NONE);
                    return true;
                } catch (IllegalArgumentException e) {
                    stopping = true;
                    asyncRecoveryType.set(ASYNC_RECOVERY_NONE);
                    return true;
                } catch (IllegalStateException e) {
                    LimeLog.warning("AsyncMediaCodec reset failed, recreating decoder");
                    try {
                        videoDecoder.release();
                    } catch (Exception ignored) {
                    }
                    videoDecoder = null;
                    int err = initializeDecoder(true);
                    if (err != 0) {
                        IllegalStateException fatal = new IllegalStateException("Async decoder recreate failed: " + err);
                        if (!reportedCrash) {
                            reportedCrash = true;
                            crashListener.notifyCrash(fatal);
                        }
                        throw new RendererException(this, fatal);
                    }
                    asyncRecoveryType.set(ASYNC_RECOVERY_NONE);
                    return true;
                }
            }
        }
        return true;
    }

    private int acquireAsyncInputBufferIndex() {
        long startMs = SystemClock.uptimeMillis();
        while (!stopping && asyncRecoveryType.get() == ASYNC_RECOVERY_NONE) {
            try {
                InputBufferSlot slot = availableInputs.poll(10, TimeUnit.MILLISECONDS);
                if (slot != null) {
                    if (slot.generation == codecGeneration.get()) {
                        return slot.index;
                    }
                    continue;
                }
                long nowNs = System.nanoTime();
                decoderWatchdog.onInputActivity(nowNs);
                if (SystemClock.uptimeMillis() - startMs >= 3000) {
                    DecoderWatchdog.Action action = decoderWatchdog.onInputStarvationTimeout(nowNs);
                    if (action == DecoderWatchdog.Action.RESTART) {
                        LimeLog.warning("AsyncMediaCodec: repeated input starvation >= 3000 ms; escalating to RESTART");
                        promoteRecovery(ASYNC_RECOVERY_RESTART);
                    } else {
                        LimeLog.warning("AsyncMediaCodec: input buffer wait exceeded 3000 ms; triggering FLUSH");
                        promoteRecovery(ASYNC_RECOVERY_FLUSH);
                    }
                    return -1;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1;
            }
        }
        return -1;
    }

    private boolean submitBufferAsync(byte[] data, int offset, int length, boolean includeCsd,
                                      long timestampUs, int codecFlags) {
        if (performAsyncRecoveryIfRequired()) {
            return false;
        }
        int inputIndex = acquireAsyncInputBufferIndex();
        if (inputIndex < 0) {
            performAsyncRecoveryIfRequired();
            return false;
        }

        synchronized (asyncCodecLock) {
            if (stopping || videoDecoder == null || asyncRecoveryType.get() != ASYNC_RECOVERY_NONE) {
                return false;
            }
            try {
                ByteBuffer buf = videoDecoder.getInputBuffer(inputIndex);
                if (buf == null) {
                    return false;
                }
                buf.clear();
                if (includeCsd) {
                    for (byte[] b : vpsBuffers) {
                        buf.put(b);
                    }
                    for (byte[] b : spsBuffers) {
                        buf.put(b);
                    }
                    for (byte[] b : ppsBuffers) {
                        buf.put(b);
                    }
                }
                if (data != null && length > 0) {
                    if (length > buf.remaining()) {
                        IllegalArgumentException ex = new IllegalArgumentException(
                                "Decode unit length " + length + " too large for async input buffer " + buf.limit());
                        if (!reportedCrash) {
                            reportedCrash = true;
                            crashListener.notifyCrash(ex);
                        }
                        throw new RendererException(this, ex);
                    }
                    buf.put(data, offset, length);
                }
                videoDecoder.queueInputBuffer(inputIndex, 0, buf.position(), timestampUs, codecFlags);
                return true;
            } catch (IllegalStateException e) {
                scheduleAsyncRecoveryForException(e);
                return false;
            }
        }
    }

    @Override
    public int submitDecodeUnit(byte[] decodeUnitData, int decodeUnitLength, int decodeUnitType,
                                int frameNumber, int frameType, char frameHostProcessingLatency,
                                long receiveTimeUs, long enqueueTimeUs) {
        if (stopping) {
            return MoonBridge.DR_OK;
        }

        if (!inputThreadRegisteredForAdpf) {
            inputThreadRegisteredForAdpf = true;
            adpfHintHelper.registerThread(Process.myTid());
        }

        if (lastFrameNumber == 0) {
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis();
        } else if (frameNumber != lastFrameNumber && frameNumber != lastFrameNumber + 1) {
            activeWindowVideoStats.recordFrameLoss(frameNumber - lastFrameNumber - 1);
        }

        if (lastFrameNumber != frameNumber && frameType == MoonBridge.FRAME_TYPE_IDR) {
            vpsBuffers.clear();
            spsBuffers.clear();
            ppsBuffers.clear();
        }

        lastFrameNumber = frameNumber;
        updatePerfOverlayWindowIfDue();

        boolean csdSubmittedForThisFrame = false;

        if (frameType == MoonBridge.FRAME_TYPE_IDR) {
            if (decodeUnitType == MoonBridge.BUFFER_TYPE_SPS && (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                numSpsIn++;
                byte[] naluBuffer;
                if (needsBaselineSpsHack) {
                    naluBuffer = patchH264Sps(decodeUnitData, decodeUnitLength, 66);
                    savedSps = patchH264Sps(decodeUnitData, decodeUnitLength, 100);
                } else {
                    naluBuffer = patchH264Sps(decodeUnitData, decodeUnitLength, 0);
                }
                spsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            } else if (decodeUnitType == MoonBridge.BUFFER_TYPE_VPS) {
                numVpsIn++;
                byte[] naluBuffer = new byte[decodeUnitLength];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, decodeUnitLength);
                vpsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            } else if (decodeUnitType == MoonBridge.BUFFER_TYPE_SPS) {
                numSpsIn++;
                byte[] naluBuffer = new byte[decodeUnitLength];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, decodeUnitLength);
                spsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            } else if (decodeUnitType == MoonBridge.BUFFER_TYPE_PPS) {
                numPpsIn++;
                byte[] naluBuffer = new byte[decodeUnitLength];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, decodeUnitLength);
                ppsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            } else if ((videoFormat & (MoonBridge.VIDEO_FORMAT_MASK_H264 | MoonBridge.VIDEO_FORMAT_MASK_H265)) != 0) {
                if (!submittedCsd || !fusedIdrFrame) {
                    if (!submitBufferAsync(null, 0, 0, true, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) {
                        return MoonBridge.DR_NEED_IDR;
                    }
                    csdSubmittedForThisFrame = true;
                    submittedCsd = true;
                    if (needsBaselineSpsHack && savedSps != null) {
                        needsBaselineSpsHack = false;
                        byte[] spsToReplay = savedSps;
                        savedSps = null;
                        if (!submitBufferAsync(spsToReplay, 0, spsToReplay.length, false, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) {
                            return MoonBridge.DR_NEED_IDR;
                        }
                    }
                }
            }
        }

        activeWindowVideoStats.recordHostProcessingLatency(frameHostProcessingLatency);
        activeWindowVideoStats.recordFrameReceived(Math.max(0L, enqueueTimeUs - receiveTimeUs));

        int codecFlags = 0;
        boolean fuseCsd = false;
        if (frameType == MoonBridge.FRAME_TYPE_IDR) {
            codecFlags |= MediaCodec.BUFFER_FLAG_SYNC_FRAME;
            if (fusedIdrFrame && !csdSubmittedForThisFrame) {
                fuseCsd = true;
            }
        }

        if (baseTimestampUs == 0) {
            baseTimestampUs = (SystemClock.uptimeMillis() * 1000) - enqueueTimeUs;
        }
        long timestampUs = baseTimestampUs + enqueueTimeUs;
        if (timestampUs <= lastTimestampUs) {
            timestampUs = lastTimestampUs + 1;
        }
        lastTimestampUs = timestampUs;

        numFramesIn++;
        long submitNs = System.nanoTime();
        long receiveDelayNs = enqueueTimeUs > receiveTimeUs ? (enqueueTimeUs - receiveTimeUs) * 1000L : 0L;
        recordFrameSubmitted(timestampUs, submitNs, receiveDelayNs);
        decoderWatchdog.onInputFrameSubmitted(submitNs);

        if (!submitBufferAsync(decodeUnitData, 0, decodeUnitLength, fuseCsd, timestampUs, codecFlags)) {
            return MoonBridge.DR_NEED_IDR;
        }
        return MoonBridge.DR_OK;
    }
}
