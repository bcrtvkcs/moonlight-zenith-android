package com.limelight.binding.video;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.os.Build;
import android.text.TextUtils;
import android.util.Range;
import android.view.Display;

import com.limelight.binding.audio.OboeAudioRenderer;
import com.limelight.preferences.GlPreferences;
import com.limelight.utils.UiHelper;

import java.util.List;
import java.util.Locale;

/**
 * On-device hardware video decoder & display diagnostics generator.
 * Runs locally without requiring a connected Sunshine/Apollo host.
 */
public final class CodecDiagnosticsHelper {

    private static final int[][] PROBE_TARGETS = new int[][]{
            {1920, 1080, 60},
            {1920, 1080, 120},
            {2560, 1440, 120},
            {3840, 2160, 60},
            {3840, 2160, 120},
    };

    private CodecDiagnosticsHelper() {
    }

    public static String buildReport(Context context) {
        Context appContext = context.getApplicationContext();
        String glRenderer = GlPreferences.readPreferences(appContext).glRenderer;
        MediaCodecHelper.initialize(appContext, glRenderer != null ? glRenderer : "");

        StringBuilder sb = new StringBuilder(2048);
        sb.append("=== Device & Display ===\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            sb.append("SoC: ").append(Build.SOC_MANUFACTURER).append(' ').append(Build.SOC_MODEL).append('\n');
            sb.append("Media Perf Class: ").append(Build.VERSION.MEDIA_PERFORMANCE_CLASS).append('\n');
        }
        sb.append("GPU: ").append(glRenderer != null && !glRenderer.isEmpty() ? glRenderer : "(unknown)").append('\n');
        appendDisplaySummary(sb, context);
        sb.append("ADPF (PerformanceHintManager): ")
                .append(AdpfHintHelper.isSupported(appContext) ? "Supported" : "Unavailable")
                .append('\n');
        boolean oboeReady = OboeAudioRenderer.isNativeAvailable();
        sb.append("Audio Engine (Oboe): ")
                .append(oboeReady ? "Available" : "Unavailable")
                .append(" | AAudio MMAP: ")
                .append(oboeReady && OboeAudioRenderer.isMMapSupported() ? "Supported" : "Unavailable")
                .append('\n');
        boolean vkSupported = Build.VERSION.SDK_INT >= VulkanVideoConfig.MIN_API_LEVEL
                && VulkanVideoBridge.isSupported();
        sb.append("Vulkan 1.1 Video Presenter (AHB+YCbCr): ")
                .append(vkSupported ? "Supported" : "Unavailable");
        if (vkSupported) {
            String vkGpu = VulkanVideoBridge.probeGpuName();
            if (vkGpu != null && !vkGpu.isEmpty()) {
                sb.append(" (").append(vkGpu).append(')');
            }
        }
        sb.append("\n\n");

        appendCodecSection(sb, "H.264 / AVC", "video/avc", MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
        sb.append('\n');
        appendCodecSection(sb, "HEVC / H.265", "video/hevc", -1);
        sb.append('\n');
        appendCodecSection(sb, "AV1", "video/av01", -1);

        return sb.toString().trim();
    }

    private static void appendDisplaySummary(StringBuilder sb, Context context) {
        try {
            Display display = UiHelper.getDisplay(context);
            if (display == null) {
                return;
            }
            float activeHz = display.getRefreshRate();
            float maxHz = activeHz;
            int activeW = 0;
            int activeH = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Display.Mode activeMode = display.getMode();
                if (activeMode != null) {
                    activeW = activeMode.getPhysicalWidth();
                    activeH = activeMode.getPhysicalHeight();
                    activeHz = activeMode.getRefreshRate();
                }
                for (Display.Mode mode : display.getSupportedModes()) {
                    if (mode.getRefreshRate() > maxHz) {
                        maxHz = mode.getRefreshRate();
                    }
                }
            }
            if (activeW > 0 && activeH > 0) {
                sb.append(String.format(Locale.US, "Display: %dx%d @ %.1f Hz (max %.1f Hz)\n",
                        activeW, activeH, activeHz, maxHz));
            } else {
                sb.append(String.format(Locale.US, "Display: %.1f Hz (max %.1f Hz)\n", activeHz, maxHz));
            }
        } catch (Exception e) {
            sb.append("Display: (error: ").append(e.getMessage()).append(")\n");
        }
    }

    private static void appendCodecSection(StringBuilder sb, String title, String mimeType, int requiredProfile) {
        sb.append("=== ").append(title).append(" ===\n");
        MediaCodecInfo decoder = MediaCodecHelper.findProbableSafeDecoder(mimeType, requiredProfile);
        if (decoder == null && "video/avc".equals(mimeType)) {
            decoder = MediaCodecHelper.findFirstDecoder(mimeType);
        }
        if (decoder == null) {
            sb.append("Decoder: None found\n");
            return;
        }

        String name = decoder.getName();
        sb.append("Decoder: ").append(name).append('\n');

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            sb.append("Hardware Accelerated: ").append(decoder.isHardwareAccelerated())
                    .append(" (SoftwareOnly: ").append(decoder.isSoftwareOnly()).append(")\n");
        }

        if ("video/hevc".equals(mimeType)) {
            sb.append("Auto Whitelisted: ").append(MediaCodecHelper.decoderIsWhitelistedForHevc(decoder)).append('\n');
        } else if ("video/av01".equals(mimeType)) {
            sb.append("Auto Whitelisted: ").append(MediaCodecHelper.isDecoderWhitelistedForAv1(decoder)).append('\n');
        }

        boolean lowLatencyFeature = MediaCodecHelper.decoderSupportsLowLatencyFeature(decoder, mimeType);
        boolean adaptivePlayback = MediaCodecHelper.decoderSupportsAdaptivePlayback(decoder, mimeType);
        boolean directSubmit = MediaCodecHelper.decoderCanDirectSubmit(name);
        boolean rfi;
        if ("video/avc".equals(mimeType)) {
            rfi = MediaCodecHelper.decoderSupportsRefFrameInvalidationAvc(name, 1080);
        } else if ("video/hevc".equals(mimeType)) {
            rfi = MediaCodecHelper.decoderSupportsRefFrameInvalidationHevc(decoder);
        } else {
            rfi = MediaCodecHelper.decoderSupportsRefFrameInvalidationAv1(decoder);
        }

        sb.append("FEATURE_LowLatency: ").append(lowLatencyFeature)
                .append(" | AdaptivePlayback: ").append(adaptivePlayback).append('\n');
        sb.append("Direct Submit: ").append(directSubmit)
                .append(" | RFI: ").append(rfi).append('\n');

        try {
            MediaCodecInfo.CodecCapabilities caps = decoder.getCapabilitiesForType(mimeType);
            if ("video/hevc".equals(mimeType) || "video/av01".equals(mimeType)) {
                int hdrProfile = "video/hevc".equals(mimeType)
                        ? MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                        : MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10;
                boolean hdr10 = false;
                for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) {
                    if (pl.profile == hdrProfile) {
                        hdr10 = true;
                        break;
                    }
                }
                sb.append("HDR10 Main10: ").append(hdr10).append('\n');
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                List<String> vendorParams = MediaCodecHelper.getSupportedLowLatencyVendorParameters(name);
                sb.append("Vendor Low-Latency Keys: ")
                        .append(vendorParams.isEmpty() ? "(none)" : TextUtils.join(", ", vendorParams))
                        .append('\n');
            }

            MediaCodecInfo.VideoCapabilities videoCaps = caps.getVideoCapabilities();
            if (videoCaps != null) {
                sb.append("Supported Targets: ");
                StringBuilder targets = new StringBuilder();
                for (int[] target : PROBE_TARGETS) {
                    boolean ok = meetsTarget(videoCaps, target[0], target[1], target[2]);
                    if (targets.length() > 0) {
                        targets.append(", ");
                    }
                    String label = formatTargetLabel(target[0], target[1], target[2]);
                    targets.append(label).append(ok ? " [OK]" : " [--]");
                }
                sb.append(targets).append('\n');
            }
        } catch (Exception e) {
            sb.append("Capabilities error: ").append(e.getMessage()).append('\n');
        }
    }

    private static boolean meetsTarget(MediaCodecInfo.VideoCapabilities caps, int width, int height, int fps) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            List<MediaCodecInfo.VideoCapabilities.PerformancePoint> points = caps.getSupportedPerformancePoints();
            if (points != null && !points.isEmpty()) {
                MediaCodecInfo.VideoCapabilities.PerformancePoint target =
                        new MediaCodecInfo.VideoCapabilities.PerformancePoint(width, height, fps);
                for (MediaCodecInfo.VideoCapabilities.PerformancePoint point : points) {
                    if (point.covers(target)) {
                        return true;
                    }
                }
                return false;
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Range<Double> achievable = caps.getAchievableFrameRatesFor(width, height);
                if (achievable != null) {
                    return fps <= achievable.getUpper();
                }
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        return caps.areSizeAndRateSupported(width, height, fps);
    }

    private static String formatTargetLabel(int width, int height, int fps) {
        if (width == 3840 && height == 2160) {
            return "4K" + fps;
        }
        return height + "p" + fps;
    }
}
