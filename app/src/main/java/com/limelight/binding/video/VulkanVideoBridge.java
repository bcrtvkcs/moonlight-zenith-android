package com.limelight.binding.video;

import android.annotation.TargetApi;
import android.graphics.ImageFormat;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Surface;

import com.limelight.LimeLog;

import java.util.ArrayDeque;

/**
 * Bridge connecting Android's MediaCodec decoder output to the standalone native Vulkan 1.1
 * upscaling & post-processing presenter ({@code libzenith_video.so}).
 *
 * Pipeline (Android 10+ / API 29+):
 *   MediaCodec -> ImageReader (ImageFormat.PRIVATE, USAGE_GPU_SAMPLED_IMAGE)
 *              -> HardwareBuffer (zero-copy AHardwareBuffer import via Vulkan YCbCr)
 *              -> FP16 Upscaler (SGSR / FSR 1 / NIS / CAS) + Post-FX (Fake-HDR / Debanding)
 *              -> SurfaceView Swapchain
 *
 * Zero-regression guarantee: this class is never instantiated and {@code libzenith_video.so} is
 * never loaded during normal streaming when all upscaling/post-processing options are OFF or
 * when HDR10 is active.
 */
public final class VulkanVideoBridge {

    private static final int IMAGE_READER_MAX_IMAGES = 5;
    private static final int MAX_HELD_IMAGES = 2;

    private static final Object LIBRARY_LOCK = new Object();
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
    private volatile boolean presentationStopped = false;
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

    public static boolean isSupported() {
        if (Build.VERSION.SDK_INT < VulkanVideoConfig.MIN_API_LEVEL) {
            return false;
        }
        synchronized (LIBRARY_LOCK) {
            if (cachedSupported != null) {
                return cachedSupported;
            }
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
        synchronized (LIBRARY_LOCK) {
            cachedSupported = supported;
        }
        return supported;
    }

    public static String probeGpuName() {
        if (!isSupported()) {
            return null;
        }
        synchronized (LIBRARY_LOCK) {
            if (cachedGpuName != null) {
                return cachedGpuName;
            }
        }
        String gpuName = null;
        try {
            gpuName = nativeProbeGpuName();
        } catch (Throwable ignored) {
        }
        synchronized (LIBRARY_LOCK) {
            cachedGpuName = gpuName;
        }
        return gpuName;
    }

    @TargetApi(Build.VERSION_CODES.Q)
    public VulkanVideoBridge(VulkanVideoConfig initialConfig) {
        this.currentConfig = initialConfig;
    }

    @TargetApi(Build.VERSION_CODES.Q)
    public boolean start(Surface displaySurface, int surfaceW, int surfaceH, int videoW, int videoH) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        if (displaySurface == null || !displaySurface.isValid() || surfaceW <= 0 || surfaceH <= 0 || videoW <= 0 || videoH <= 0) {
            return false;
        }
        if (!ensureLibraryLoaded()) {
            return false;
        }

        synchronized (presenterLock) {
            if (nativeHandle != 0L) {
                return true;
            }

            long handle = nativeCreate(displaySurface, surfaceW, surfaceH, videoW, videoH);
            if (handle == 0L) {
                LimeLog.warning("Failed to initialize ZenithVulkanPresenter; falling back to direct SurfaceView");
                return false;
            }

            try {
                presenterThread = new HandlerThread("Video - Vulkan Presenter", Process.THREAD_PRIORITY_URGENT_DISPLAY);
                presenterThread.start();
                presenterHandler = new Handler(presenterThread.getLooper());

                imageReader = ImageReader.newInstance(
                        videoW,
                        videoH,
                        ImageFormat.PRIVATE,
                        IMAGE_READER_MAX_IMAGES,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
                imageReader.setOnImageAvailableListener(this::onImageAvailable, presenterHandler);

                nativeHandle = handle;
                presentationStopped = false;
                applyConfigLocked(currentConfig);
                LimeLog.info("VulkanVideoBridge started (" + videoW + "x" + videoH + " -> "
                        + surfaceW + "x" + surfaceH + ", pipeline=" + currentConfig.formatActivePipelineBadge() + ")");
                return true;
            } catch (Throwable t) {
                LimeLog.warning("VulkanVideoBridge setup error: " + t.getMessage());
                nativeDestroy(handle);
                cleanupImageReaderAndThreadLocked();
                return false;
            }
        }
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
        synchronized (presenterLock) {
            if (nativeHandle != 0L && !presentationStopped) {
                nativeResize(nativeHandle, surfaceW, surfaceH);
            }
        }
    }

    public void updateConfig(VulkanVideoConfig config) {
        if (config == null) {
            return;
        }
        currentConfig = config;
        synchronized (presenterLock) {
            if (nativeHandle != 0L && !presentationStopped) {
                applyConfigLocked(config);
            }
        }
    }

    public VulkanVideoConfig getCurrentConfig() {
        return currentConfig;
    }

    public float getLastFrameGpuMs() {
        synchronized (presenterLock) {
            if (nativeHandle != 0L && !presentationStopped) {
                return nativeGetLastFrameGpuMs(nativeHandle);
            }
            return 0.0f;
        }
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
            image = reader.acquireLatestImage();
        } catch (IllegalStateException e) {
            return;
        }
        if (image == null) {
            return;
        }

        synchronized (presenterLock) {
            if (presentationStopped || nativeHandle == 0L) {
                image.close();
                return;
            }

            HardwareBuffer hb = null;
            try {
                hb = image.getHardwareBuffer();
                if (hb == null) {
                    image.close();
                    return;
                }
                nativeRenderFrame(nativeHandle, hb, image.getWidth(), image.getHeight());
            } catch (Throwable t) {
                LimeLog.warning("VulkanVideoBridge renderFrame error: " + t.getMessage());
            } finally {
                if (hb != null) {
                    hb.close();
                }
            }

            // Keep the last 2 Images alive in lockstep with kMaxFramesInFlight before returning to ImageReader
            heldImages.addLast(image);
            while (heldImages.size() > MAX_HELD_IMAGES) {
                Image oldest = heldImages.removeFirst();
                oldest.close();
            }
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
    private static native long nativeCreate(Surface surface, int surfaceW, int surfaceH, int videoW, int videoH);
    private static native void nativeResize(long handle, int surfaceW, int surfaceH);
    private static native void nativeSetConfig(long handle, int upscalerMode, float sharpness01,
                                               boolean debanding, boolean fakeHdr, boolean stretchVideo,
                                               float brightness, float contrast, float gamma, float saturation);
    private static native boolean nativeRenderFrame(long handle, HardwareBuffer hardwareBuffer, int srcW, int srcH);
    private static native float nativeGetLastFrameGpuMs(long handle);
    private static native void nativeDestroy(long handle);
}
