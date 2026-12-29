package com.limelight.binding.video;

import com.limelight.preferences.PreferenceConfiguration;

/**
 * Pure, immutable configuration & activation policy for the native Android Vulkan
 * upscaler and post-processing pipeline ({@link VulkanVideoBridge}).
 *
 * Kept free of Android framework calls so all parsing, clamping, and bypass rules
 * are directly verifiable in JVM unit tests.
 */
public final class VulkanVideoConfig {

    public static final int MIN_API_LEVEL = 29; // Android 10 (ImageReader AHardwareBuffer usage)

    // Must match zenith::UpscalerMode in zenith_vulkan_presenter.h
    public static final int MODE_NONE = 0;
    public static final int MODE_SGSR = 1;
    public static final int MODE_SGSR_HQ = 2;
    public static final int MODE_FSR1 = 3;
    public static final int MODE_NIS = 4;
    public static final int MODE_CAS = 5;

    public final String upscalerKey;
    public final int upscalerMode;
    public final int sharpnessPercent;
    public final float sharpness01;
    public final boolean debanding;
    public final boolean fakeHdr;
    public final boolean stretchVideo;
    public final float brightness;
    public final float contrast;
    public final float gamma;
    public final float saturation;

    public VulkanVideoConfig(String upscalerKey,
                             int sharpnessPercent,
                             boolean debanding,
                             boolean fakeHdr,
                             boolean stretchVideo,
                             float brightness,
                             float contrast,
                             float gamma,
                             float saturation) {
        this.upscalerMode = parseUpscalerMode(upscalerKey);
        this.upscalerKey = modeToKey(this.upscalerMode);
        this.sharpnessPercent = clampSharpnessPercent(sharpnessPercent);
        this.sharpness01 = this.sharpnessPercent / 100.0f;
        this.debanding = debanding;
        this.fakeHdr = fakeHdr;
        this.stretchVideo = stretchVideo;
        this.brightness = clamp(brightness, -1.0f, 1.0f);
        this.contrast = clamp(contrast, -0.5f, 1.0f);
        this.gamma = clamp(gamma, 0.1f, 5.0f);
        this.saturation = clamp(saturation, 0.0f, 2.0f);
    }

    public static VulkanVideoConfig fromPreferences(PreferenceConfiguration prefs) {
        if (prefs == null) {
            return new VulkanVideoConfig(
                    PreferenceConfiguration.VIDEO_UPSCALER_NONE,
                    PreferenceConfiguration.DEFAULT_VIDEO_SHARPNESS,
                    false, false, false,
                    0.0f, 0.0f, 1.0f, 1.0f);
        }
        return new VulkanVideoConfig(
                prefs.videoUpscaler,
                prefs.videoSharpness,
                prefs.videoDebanding,
                prefs.videoFakeHdr,
                prefs.stretchVideo,
                0.0f, 0.0f, 1.0f, 1.0f);
    }

    public static int parseUpscalerMode(String key) {
        if (key == null) {
            return MODE_NONE;
        }
        switch (key) {
            case PreferenceConfiguration.VIDEO_UPSCALER_SGSR:
                return MODE_SGSR;
            case PreferenceConfiguration.VIDEO_UPSCALER_SGSR_HQ:
                return MODE_SGSR_HQ;
            case PreferenceConfiguration.VIDEO_UPSCALER_FSR1:
                return MODE_FSR1;
            case PreferenceConfiguration.VIDEO_UPSCALER_NIS:
                return MODE_NIS;
            case PreferenceConfiguration.VIDEO_UPSCALER_CAS:
                return MODE_CAS;
            case PreferenceConfiguration.VIDEO_UPSCALER_NONE:
            default:
                return MODE_NONE;
        }
    }

    public static String modeToKey(int mode) {
        switch (mode) {
            case MODE_SGSR:
                return PreferenceConfiguration.VIDEO_UPSCALER_SGSR;
            case MODE_SGSR_HQ:
                return PreferenceConfiguration.VIDEO_UPSCALER_SGSR_HQ;
            case MODE_FSR1:
                return PreferenceConfiguration.VIDEO_UPSCALER_FSR1;
            case MODE_NIS:
                return PreferenceConfiguration.VIDEO_UPSCALER_NIS;
            case MODE_CAS:
                return PreferenceConfiguration.VIDEO_UPSCALER_CAS;
            case MODE_NONE:
            default:
                return PreferenceConfiguration.VIDEO_UPSCALER_NONE;
        }
    }

    public static String shortLabelForKey(String key) {
        switch (parseUpscalerMode(key)) {
            case MODE_SGSR:
                return "SGSR";
            case MODE_SGSR_HQ:
                return "SGSR HQ";
            case MODE_FSR1:
                return "FSR 1";
            case MODE_NIS:
                return "NIS";
            case MODE_CAS:
                return "CAS";
            case MODE_NONE:
            default:
                return "Off";
        }
    }

    public static int clampSharpnessPercent(int percent) {
        if (percent < 0) return 0;
        if (percent > 100) return 100;
        return percent;
    }

    public boolean isColorGradeActive() {
        return Math.abs(brightness) > 0.001f
                || Math.abs(contrast) > 0.001f
                || Math.abs(gamma - 1.0f) > 0.001f
                || Math.abs(saturation - 1.0f) > 0.001f;
    }

    /**
     * Returns true if at least one Vulkan shader pass (upscaler or post-process effect) is requested.
     * When false, the app stays on the zero-copy MediaCodec -> SurfaceView hardware overlay path.
     */
    public boolean isAnyEffectEnabled() {
        return upscalerMode != MODE_NONE || debanding || fakeHdr || isColorGradeActive();
    }

    public static boolean isPipelineRequested(PreferenceConfiguration prefs) {
        return fromPreferences(prefs).isAnyEffectEnabled();
    }

    /**
     * Evaluates whether the Vulkan presenter should be activated for this stream session.
     * Automatically bypasses on HDR10 streams (10-bit PQ) and devices below API 29 or without
     * Vulkan 1.1 AHB + YCbCr support so the zero-copy MediaCodec -> SurfaceView path is preserved.
     */
    public static boolean shouldActivatePipeline(VulkanVideoConfig config,
                                                 boolean willStreamHdr,
                                                 int sdkInt,
                                                 boolean vulkanSupported) {
        if (config == null || !config.isAnyEffectEnabled()) {
            return false;
        }
        if (willStreamHdr) {
            return false;
        }
        if (sdkInt < MIN_API_LEVEL) {
            return false;
        }
        return vulkanSupported;
    }

    public String formatActivePipelineBadge() {
        StringBuilder sb = new StringBuilder();
        if (upscalerMode != MODE_NONE) {
            sb.append(shortLabelForKey(upscalerKey));
        }
        if (fakeHdr) {
            if (sb.length() > 0) sb.append('+');
            sb.append("FakeHDR");
        }
        if (debanding) {
            if (sb.length() > 0) sb.append('+');
            sb.append("Deband");
        }
        if (isColorGradeActive()) {
            if (sb.length() > 0) sb.append('+');
            sb.append("Color");
        }
        return sb.length() > 0 ? sb.toString() : "Bypass";
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
