package com.limelight.binding.video;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Surface;

import com.limelight.LimeLog;

import java.io.File;
import java.util.ArrayDeque;

/**
 * Bridge connecting Android's MediaCodec decoder output to the standalone native Vulkan 1.1
 * upscaling & post-processing presenter ({@code libzenith_video.so}).
 *
 * Key properties:
 * - Zero UI-thread freeze: ImageReader is created immediately (<1 ms), while Vulkan device/swapchain
 *   creation and persistent VkPipelineCache loading run asynchronously on {@code presenterThread}.
 * - 3-tier background warmup: only the active initial mode compiles at stream start; remaining modes
 *   pre-warm on a background thread (IDLE ~1/4x -> MENU ~1/2x -> URGENT 1x on selection).
 * - Zero-regression guarantee: never instantiated and {@code libzenith_video.so} is never loaded
 *   when upscaling/post-processing are OFF or when HDR10 is active.
 */
public final class VulkanVideoBridge {

    public static final int WARMUP_TIER_IDLE = 0;
    public static final int WARMUP_TIER_MENU = 1;
    public static final int WARMUP_TIER_URGENT = 2;

    public static final int COLOR_SPACE_AUTO = 0;
    public static final int COLOR_SPACE_BT601 = 1;
    public static final int COLOR_SPACE_BT709 = 2;

    public interface OnFallbackListener {
        void onVulkanFallback(String reason);
    }

    private static final int IMAGE_READER_MAX_IMAGES = 5;
    private static final int MAX_HELD_IMAGES = 2;
    private static final int MAX_CONSECUTIVE_RENDER_FAILURES = 10;
    private static final String PIPELINE_CACHE_FILENAME = "zenith_vk_pipeline_cache.bin";

    private static final Object LIBRARY_LOCK = new Object();
    private static final Object PROBE_LOCK = new Object();
    private static boolean libraryLoadAttempted = false;
    private static boolean libraryLoaded = false;
    private static Boolean cachedSupported = null;
    private static String cachedGpuName = null;

    private final Object presenterLock = new Object();
    private final ArrayDeque<Image> heldImages = new ArrayDeque<>(MAX_HELD_IMAGES + 1);

    private HandlerThread presenterThread;
    private Handler presenterHandler;
    private ImageReader imageReader;
    private long nativeHandle = 0L;
    private int pendingResizeW = 0;
    private int pendingResizeH = 0;
    private int currentWarmupTier = WARMUP_TIER_IDLE;
    private boolean allowFrameDrop = true;
    private int colorSpaceHint = COLOR_SPACE_AUTO;
    private boolean fullRangeHint = false;
    private int consecutiveRenderFailures = 0;
    private boolean fallbackNotified = false;
    private volatile OnFallbackListener fallbackListener;
    private volatile AdpfHintHelper adpfHintHelper;
    private volatile boolean presentationStopped = false;
    private volatile boolean initFailed = false;
    private volatile float cachedLastGpuMs = -1.0f;
    private volatile int cachedActiveStatusFlags = 0;
    private volatile VulkanVideoConfig currentConfig;

    private static boolean ensureLibraryLoaded() {
        if (Build.VERSION.SDK_INT < VulkanVideoConfig.MIN_API_LEVEL) {
            return false;
        }
        synchronized (LIBRARY_LOCK) {
            if (!libraryLoadAttempted) {
                libraryLoadAttempted = true;
                try {
                    System.loadLibrary("zenith_video");
                    libraryLoaded = true;
                } catch (UnsatisfiedLinkError | SecurityException e) {
                    LimeLog.warning("libzenith_video unavailable: " + e.getMessage());
                    libraryLoaded = false;
                }
            }
            return libraryLoaded;
        }
    }

    public static boolean isNativeAvailable() {
        return ensureLibraryLoaded();
    }

    /**
     * Triggers Vulkan 1.1 AHB+YCbCr capability probing on a background thread so
     * {@link #isSupported()} returns instantaneously without blocking the UI thread.
     */
    public static void prewarmSupportAsync() {
        if (Build.VERSION.SDK_INT < VulkanVideoConfig.MIN_API_LEVEL) {
            return;
        }
        synchronized (LIBRARY_LOCK) {
            if (cachedSupported != null) {
                return;
            }
        }
        Thread t = new Thread(VulkanVideoBridge::isSupported, "VulkanSupportProbe");
        t.setDaemon(true);
        t.start();
    }

    public static boolean isSupported() {
        if (Build.VERSION.SDK_INT < VulkanVideoConfig.MIN_API_LEVEL) {
            return false;
        }
        synchronized (PROBE_LOCK) {
            if (cachedSupported != null) {
                return cachedSupported;
            }
            if (!ensureLibraryLoaded()) {
                return false;
            }
            boolean supported;
            try {
                supported = nativeIsSupported();
            } catch (Throwable t) {
                LimeLog.warning("Vulkan presenter probe failed: " + t.getMessage());
                supported = false;
            }
            cachedSupported = supported;
            return supported;
        }
    }

    public static String probeGpuName() {
        if (!isSupported()) {
            return null;
        }
        synchronized (PROBE_LOCK) {
            if (cachedGpuName != null) {
                return cachedGpuName;
            }
            String gpuName = null;
            try {
                gpuName = nativeProbeGpuName();
            } catch (Throwable ignored) {
            }
            cachedGpuName = gpuName;
            return gpuName;
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    public VulkanVideoBridge(VulkanVideoConfig initialConfig) {
        this.currentConfig = initialConfig;
        this.cachedActiveStatusFlags = initialConfig != null ? initialConfig.upscalerMode : VulkanVideoConfig.UPSCALER_NONE;
    }

    public void setFallbackListener(OnFallbackListener listener) {
        this.fallbackListener = listener;
    }

    public void setAdpfHintHelper(AdpfHintHelper helper) {
        this.adpfHintHelper = helper;
    }

    public boolean start(Context context, Surface displaySurface,
                         int surfaceW, int surfaceH, int videoW, int videoH) {
        return start(context, displaySurface, surfaceW, surfaceH, videoW, videoH,
                true, COLOR_SPACE_AUTO, false);
    }

    /**
     * Immediately prepares the ImageReader decoder target (<1 ms on UI thread) and schedules
     * Vulkan device, swapchain, and persistent VkPipelineCache initialization asynchronously
     * on {@code presenterThread} before any decoded frames are processed.
     */
    @TargetApi(Build.VERSION_CODES.Q)
    public boolean start(Context context, Surface displaySurface,
                         int surfaceW, int surfaceH, int videoW, int videoH,
                         boolean allowFrameDrop, int colorSpaceHint, boolean fullRangeHint) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        if (displaySurface == null || !displaySurface.isValid() ||
                surfaceW <= 0 || surfaceH <= 0 || videoW <= 0 || videoH <= 0) {
            return false;
        }
        if (!ensureLibraryLoaded()) {
            return false;
        }

        final String cachePath = resolvePipelineCachePath(context);

        synchronized (presenterLock) {
            if (imageReader != null) {
                return true;
            }
            try {
                presenterThread = new HandlerThread("Video - Vulkan Presenter", Process.THREAD_PRIORITY_URGENT_DISPLAY);
                presenterThread.start();
                presenterHandler = new Handler(presenterThread.getLooper());

                this.allowFrameDrop = allowFrameDrop;
                this.colorSpaceHint = colorSpaceHint;
                this.fullRangeHint = fullRangeHint;
                presentationStopped = false;
                initFailed = false;
                fallbackNotified = false;
                consecutiveRenderFailures = 0;
                cachedLastGpuMs = -1.0f;
                pendingResizeW = 0;
                pendingResizeH = 0;

                // Post native Vulkan creation FIRST on presenterHandler so it strictly precedes
                // every onImageAvailable callback dispatched on the same HandlerThread.
                presenterHandler.post(() -> initializeNativeOnPresenterThread(
                        displaySurface, surfaceW, surfaceH, videoW, videoH, cachePath));

                imageReader = ImageReader.newInstance(
                        videoW,
                        videoH,
                        ImageFormat.PRIVATE,
                        IMAGE_READER_MAX_IMAGES,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
                imageReader.setOnImageAvailableListener(this::onImageAvailable, presenterHandler);

                LimeLog.info("VulkanVideoBridge scheduled async init (" + videoW + "x" + videoH + " -> "
                        + surfaceW + "x" + surfaceH + ", pipeline=" + currentConfig.formatActivePipelineBadge()
                        + ", allowDrop=" + allowFrameDrop + ")");
                return true;
            } catch (Throwable t) {
                LimeLog.warning("VulkanVideoBridge setup error: " + t.getMessage());
                cleanupImageReaderAndThreadLocked();
                return false;
            }
        }
    }

    private void initializeNativeOnPresenterThread(Surface displaySurface,
                                                   int surfaceW, int surfaceH,
                                                   int videoW, int videoH,
                                                   String cachePath) {
        AdpfHintHelper helper = adpfHintHelper;
        if (helper != null) {
            helper.registerThread(Process.myTid());
        }

        boolean shouldNotifyFallback = false;
        synchronized (presenterLock) {
            if (presentationStopped || nativeHandle != 0L) {
                return;
            }
            if (!displaySurface.isValid()) {
                initFailed = true;
                shouldNotifyFallback = !fallbackNotified;
                fallbackNotified = true;
            } else {
                VulkanVideoConfig cfg = currentConfig;
                int w = pendingResizeW > 0 ? pendingResizeW : surfaceW;
                int h = pendingResizeH > 0 ? pendingResizeH : surfaceH;
                pendingResizeW = 0;
                pendingResizeH = 0;

                long handle = nativeCreate(
                        displaySurface, w, h, videoW, videoH,
                        cachePath,
                        cfg.upscalerMode,
                        cfg.sharpness01,
                        cfg.debanding,
                        cfg.fakeHdr,
                        cfg.stretchVideo,
                        allowFrameDrop,
                        colorSpaceHint,
                        fullRangeHint);
                if (handle == 0L) {
                    initFailed = true;
                    shouldNotifyFallback = !fallbackNotified;
                    fallbackNotified = true;
                    LimeLog.warning("Async ZenithVulkanPresenter initialization failed");
                } else {
                    nativeHandle = handle;
                    if (currentWarmupTier != WARMUP_TIER_IDLE) {
                        nativeSetWarmupTier(nativeHandle, currentWarmupTier);
                    }
                    applyConfigLocked(currentConfig);
                    cachedActiveStatusFlags = nativeGetActiveStatusFlags(nativeHandle);
                }
            }
        }

        if (shouldNotifyFallback) {
            notifyFallback("Async Vulkan initialization failed");
        }
    }

    private void notifyFallback(String reason) {
        OnFallbackListener listener = fallbackListener;
        if (listener != null) {
            listener.onVulkanFallback(reason);
        }
    }

    private static String resolvePipelineCachePath(Context context) {
        if (context == null) {
            return "";
        }
        try {
            File dir = context.getCodeCacheDir();
            if (dir == null) {
                dir = context.getCacheDir();
            }
            if (dir != null) {
                return new File(dir, PIPELINE_CACHE_FILENAME).getAbsolutePath();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    public Surface getDecoderInputSurface() {
        synchronized (presenterLock) {
            return imageReader != null ? imageReader.getSurface() : null;
        }
    }

    public void onSurfaceResized(int surfaceW, int surfaceH) {
        if (surfaceW <= 0 || surfaceH <= 0) {
            return;
        }
        Handler h = presenterHandler;
        if (h != null && !presentationStopped) {
            h.post(() -> {
                synchronized (presenterLock) {
                    if (presentationStopped) {
                        return;
                    }
                    if (nativeHandle != 0L) {
                        nativeResize(nativeHandle, surfaceW, surfaceH);
                    } else {
                        pendingResizeW = surfaceW;
                        pendingResizeH = surfaceH;
                    }
                }
            });
            return;
        }
        synchronized (presenterLock) {
            if (!presentationStopped && nativeHandle == 0L) {
                pendingResizeW = surfaceW;
                pendingResizeH = surfaceH;
            }
        }
    }

    public void updateConfig(VulkanVideoConfig config) {
        if (config == null) {
            return;
        }
        currentConfig = config;
        Handler h = presenterHandler;
        if (h != null && !presentationStopped) {
            h.post(() -> {
                synchronized (presenterLock) {
                    if (nativeHandle != 0L && !presentationStopped) {
                        applyConfigLocked(currentConfig);
                    }
                }
            });
        }
    }

    public void setColorMetadata(int colorSpaceHint, boolean fullRangeHint) {
        Handler h = presenterHandler;
        if (h != null && !presentationStopped) {
            h.post(() -> {
                synchronized (presenterLock) {
                    this.colorSpaceHint = colorSpaceHint;
                    this.fullRangeHint = fullRangeHint;
                    if (nativeHandle != 0L && !presentationStopped) {
                        nativeSetColorMetadata(nativeHandle, colorSpaceHint, fullRangeHint);
                    }
                }
            });
        }
    }

    public void setWarmupTier(int tier) {
        Handler h = presenterHandler;
        if (h != null && !presentationStopped) {
            h.post(() -> {
                synchronized (presenterLock) {
                    currentWarmupTier = tier;
                    if (nativeHandle != 0L && !presentationStopped) {
                        nativeSetWarmupTier(nativeHandle, tier);
                    }
                }
            });
            return;
        }
        synchronized (presenterLock) {
            currentWarmupTier = tier;
        }
    }

    public VulkanVideoConfig getCurrentConfig() {
        return currentConfig;
    }

    public float getLastFrameGpuMs() {
        return presentationStopped || initFailed ? -1.0f : cachedLastGpuMs;
    }

    public String getRuntimePipelineBadge() {
        if (initFailed || presentationStopped) {
            return "Off";
        }
        int flags = cachedActiveStatusFlags;
        int activeMode = flags & 0xFF;
        boolean compiling = (flags & 0x100) != 0;
        boolean deband = (flags & 0x200) != 0;
        boolean fakeHdr = (flags & 0x400) != 0;

        StringBuilder sb = new StringBuilder();
        switch (activeMode) {
            case VulkanVideoConfig.UPSCALER_SGSR: sb.append("SGSR"); break;
            case VulkanVideoConfig.UPSCALER_SGSR_HQ: sb.append("SGSR HQ"); break;
            case VulkanVideoConfig.UPSCALER_FSR1: sb.append("FSR 1"); break;
            case VulkanVideoConfig.UPSCALER_NIS: sb.append("NIS"); break;
            case VulkanVideoConfig.UPSCALER_CAS: sb.append("CAS"); break;
            default: sb.append("Bypass"); break;
        }
        if (deband) sb.append(" + Deband");
        if (fakeHdr) sb.append(" + HDR");
        if (compiling) sb.append(" …");
        return sb.toString();
    }

    /**
     * Immediately halts Vulkan swapchain presentation and releases the underlying ANativeWindow
     * (must be called before SurfaceHolder.Callback.surfaceDestroyed() returns), while keeping
     * the ImageReader producer surface open until MediaCodec finishes stopping.
     */
    public void stopPresentation() {
        synchronized (presenterLock) {
            presentationStopped = true;
            if (nativeHandle != 0L) {
                nativeDestroy(nativeHandle);
                nativeHandle = 0L;
            }
            drainHeldImagesLocked();
        }
    }

    /**
     * Full teardown: stops presentation, quits the presenter thread, and closes ImageReader.
     * Call after the video decoder/connection has been stopped (or in Activity.onDestroy()).
     */
    public void release() {
        HandlerThread threadToJoin;
        synchronized (presenterLock) {
            presentationStopped = true;
            if (nativeHandle != 0L) {
                nativeDestroy(nativeHandle);
                nativeHandle = 0L;
            }
            drainHeldImagesLocked();
            if (imageReader != null) {
                try {
                    imageReader.setOnImageAvailableListener(null, null);
                } catch (Exception ignored) {
                }
                try {
                    imageReader.close();
                } catch (Exception ignored) {
                }
                imageReader = null;
            }
            threadToJoin = presenterThread;
            presenterThread = null;
            presenterHandler = null;
        }

        if (threadToJoin != null) {
            threadToJoin.quitSafely();
            try {
                threadToJoin.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private void onImageAvailable(ImageReader reader) {
        Image image;
        try {
            image = allowFrameDrop ? reader.acquireLatestImage() : reader.acquireNextImage();
        } catch (IllegalStateException e) {
            return;
        }
        if (image == null) {
            return;
        }

        boolean shouldNotifyFallback = false;
        synchronized (presenterLock) {
            if (presentationStopped || initFailed || nativeHandle == 0L) {
                image.close();
                return;
            }

            boolean rendered = false;
            HardwareBuffer hb = null;
            try {
                hb = image.getHardwareBuffer();
                if (hb != null) {
                    Rect crop = image.getCropRect();
                    int cropL = crop != null ? crop.left : 0;
                    int cropT = crop != null ? crop.top : 0;
                    int cropR = crop != null && crop.right > cropL ? crop.right : image.getWidth();
                    int cropB = crop != null && crop.bottom > cropT ? crop.bottom : image.getHeight();
                    rendered = nativeRenderFrame(nativeHandle, hb, cropL, cropT, cropR, cropB);
                    if (rendered) {
                        consecutiveRenderFailures = 0;
                        cachedLastGpuMs = nativeGetLastFrameGpuMs(nativeHandle);
                        cachedActiveStatusFlags = nativeGetActiveStatusFlags(nativeHandle);
                    }
                }
            } catch (Throwable t) {
                LimeLog.warning("VulkanVideoBridge renderFrame error: " + t.getMessage());
            } finally {
                if (hb != null) {
                    hb.close();
                }
            }

            if (!rendered) {
                // Frame was not submitted to GPU (e.g. OUT_OF_DATE or error): close THIS image
                // without evicting an in-flight Image still being read by the GPU.
                image.close();
                consecutiveRenderFailures++;
                if (consecutiveRenderFailures >= MAX_CONSECUTIVE_RENDER_FAILURES) {
                    initFailed = true;
                    shouldNotifyFallback = !fallbackNotified;
                    fallbackNotified = true;
                    LimeLog.warning("VulkanVideoBridge exceeded max consecutive render failures ("
                            + consecutiveRenderFailures + "); falling back to direct SurfaceView");
                }
                if (!shouldNotifyFallback) {
                    return;
                }
            } else {
                // Keep the last 2 Images alive in lockstep with kMaxFramesInFlight before returning to ImageReader
                heldImages.addLast(image);
                while (heldImages.size() > MAX_HELD_IMAGES) {
                    Image oldest = heldImages.removeFirst();
                    oldest.close();
                }
                return;
            }
        }

        if (shouldNotifyFallback) {
            notifyFallback("Persistent Vulkan renderFrame failure");
        }
    }

    private void applyConfigLocked(VulkanVideoConfig cfg) {
        nativeSetConfig(
                nativeHandle,
                cfg.upscalerMode,
                cfg.sharpness01,
                cfg.debanding,
                cfg.fakeHdr,
                cfg.stretchVideo,
                cfg.brightness,
                cfg.contrast,
                cfg.gamma,
                cfg.saturation);
    }

    private void drainHeldImagesLocked() {
        while (!heldImages.isEmpty()) {
            try {
                heldImages.removeFirst().close();
            } catch (Exception ignored) {
            }
        }
    }

    private void cleanupImageReaderAndThreadLocked() {
        drainHeldImagesLocked();
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Exception ignored) {
            }
            imageReader = null;
        }
        if (presenterThread != null) {
            presenterThread.quitSafely();
            presenterThread = null;
            presenterHandler = null;
        }
    }

    private static native boolean nativeIsSupported();
    private static native String nativeProbeGpuName();
    private static native long nativeCreate(Surface surface, int surfaceW, int surfaceH,
                                            int videoW, int videoH, String pipelineCachePath,
                                            int upscalerMode, float sharpness01,
                                            boolean debanding, boolean fakeHdr, boolean stretchVideo,
                                            boolean allowFrameDrop, int colorSpaceHint, boolean fullRangeHint);
    private static native void nativeResize(long handle, int surfaceW, int surfaceH);
    private static native void nativeSetConfig(long handle, int upscalerMode, float sharpness01,
                                               boolean debanding, boolean fakeHdr, boolean stretchVideo,
                                               float brightness, float contrast, float gamma, float saturation);
    private static native void nativeSetColorMetadata(long handle, int colorSpaceHint, boolean fullRangeHint);
    private static native void nativeSetWarmupTier(long handle, int tier);
    private static native boolean nativeRenderFrame(long handle, HardwareBuffer hardwareBuffer,
                                                    int cropLeft, int cropTop, int cropRight, int cropBottom);
    private static native float nativeGetLastFrameGpuMs(long handle);
    private static native int nativeGetActiveStatusFlags(long handle);
    private static native void nativeDestroy(long handle);
}
