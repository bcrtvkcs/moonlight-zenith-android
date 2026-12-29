package com.limelight.binding.video;

import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VulkanVideoConfigTest {

    @Test
    public void parseAndRoundTripAllUpscalerModes() {
        assertEquals(VulkanVideoConfig.MODE_NONE, VulkanVideoConfig.parseUpscalerMode(null));
        assertEquals(VulkanVideoConfig.MODE_NONE, VulkanVideoConfig.parseUpscalerMode("unknown"));
        assertEquals(VulkanVideoConfig.MODE_NONE, VulkanVideoConfig.parseUpscalerMode(PreferenceConfiguration.VIDEO_UPSCALER_NONE));
        assertEquals(VulkanVideoConfig.MODE_SGSR, VulkanVideoConfig.parseUpscalerMode(PreferenceConfiguration.VIDEO_UPSCALER_SGSR));
        assertEquals(VulkanVideoConfig.MODE_SGSR_HQ, VulkanVideoConfig.parseUpscalerMode(PreferenceConfiguration.VIDEO_UPSCALER_SGSR_HQ));
        assertEquals(VulkanVideoConfig.MODE_FSR1, VulkanVideoConfig.parseUpscalerMode(PreferenceConfiguration.VIDEO_UPSCALER_FSR1));
        assertEquals(VulkanVideoConfig.MODE_NIS, VulkanVideoConfig.parseUpscalerMode(PreferenceConfiguration.VIDEO_UPSCALER_NIS));
        assertEquals(VulkanVideoConfig.MODE_CAS, VulkanVideoConfig.parseUpscalerMode(PreferenceConfiguration.VIDEO_UPSCALER_CAS));

        assertEquals(PreferenceConfiguration.VIDEO_UPSCALER_SGSR, VulkanVideoConfig.modeToKey(VulkanVideoConfig.MODE_SGSR));
        assertEquals(PreferenceConfiguration.VIDEO_UPSCALER_SGSR_HQ, VulkanVideoConfig.modeToKey(VulkanVideoConfig.MODE_SGSR_HQ));
        assertEquals(PreferenceConfiguration.VIDEO_UPSCALER_FSR1, VulkanVideoConfig.modeToKey(VulkanVideoConfig.MODE_FSR1));
        assertEquals(PreferenceConfiguration.VIDEO_UPSCALER_NIS, VulkanVideoConfig.modeToKey(VulkanVideoConfig.MODE_NIS));
        assertEquals(PreferenceConfiguration.VIDEO_UPSCALER_CAS, VulkanVideoConfig.modeToKey(VulkanVideoConfig.MODE_CAS));
        assertEquals(PreferenceConfiguration.VIDEO_UPSCALER_NONE, VulkanVideoConfig.modeToKey(VulkanVideoConfig.MODE_NONE));
    }

    @Test
    public void sharpnessClampedToZeroOneHundred() {
        VulkanVideoConfig low = new VulkanVideoConfig("sgsr", -25, false, false, false, 0f, 0f, 1f, 1f);
        assertEquals(0, low.sharpnessPercent);
        assertEquals(0.0f, low.sharpness01, 0.0001f);

        VulkanVideoConfig high = new VulkanVideoConfig("fsr1", 250, false, false, false, 0f, 0f, 1f, 1f);
        assertEquals(100, high.sharpnessPercent);
        assertEquals(1.0f, high.sharpness01, 0.0001f);

        VulkanVideoConfig mid = new VulkanVideoConfig("nis", 65, false, false, false, 0f, 0f, 1f, 1f);
        assertEquals(65, mid.sharpnessPercent);
        assertEquals(0.65f, mid.sharpness01, 0.0001f);
    }

    @Test
    public void defaultOffConfigPreservesZeroCopyFastPath() {
        PreferenceConfiguration prefs = new PreferenceConfiguration();
        prefs.videoUpscaler = PreferenceConfiguration.VIDEO_UPSCALER_NONE;
        prefs.videoSharpness = 50;
        prefs.videoDebanding = false;
        prefs.videoFakeHdr = false;

        VulkanVideoConfig cfg = VulkanVideoConfig.fromPreferences(prefs);
        assertFalse(cfg.isColorGradeActive());
        assertFalse(cfg.isAnyEffectEnabled());
        assertFalse(VulkanVideoConfig.isPipelineRequested(prefs));
        assertFalse(VulkanVideoConfig.shouldActivatePipeline(cfg, false, 35, true));
    }

    @Test
    public void hdr10AndBelowApi29AutomaticallyBypassPipeline() {
        VulkanVideoConfig cfg = new VulkanVideoConfig("sgsr_hq", 70, true, true, false, 0f, 0f, 1f, 1f);
        assertTrue(cfg.isAnyEffectEnabled());

        // SDR + API 29+ + Vulkan supported -> activates
        assertTrue(VulkanVideoConfig.shouldActivatePipeline(cfg, false, 29, true));
        assertTrue(VulkanVideoConfig.shouldActivatePipeline(cfg, false, 37, true));

        // HDR10 -> must bypass 8-bit Vulkan pipeline
        assertFalse(VulkanVideoConfig.shouldActivatePipeline(cfg, true, 37, true));

        // Below Android 10 (API 29) -> must bypass
        assertFalse(VulkanVideoConfig.shouldActivatePipeline(cfg, false, 28, true));

        // Unsupported Vulkan driver -> must bypass
        assertFalse(VulkanVideoConfig.shouldActivatePipeline(cfg, false, 35, false));
    }

    @Test
    public void postProcessingOnlyActivatesPipelineAndFormatsBadge() {
        VulkanVideoConfig debandOnly = new VulkanVideoConfig("none", 50, true, false, false, 0f, 0f, 1f, 1f);
        assertTrue(debandOnly.isAnyEffectEnabled());
        assertEquals("Deband", debandOnly.formatActivePipelineBadge());

        VulkanVideoConfig combined = new VulkanVideoConfig("fsr1", 50, true, true, false, 0.1f, 0f, 1f, 1f);
        assertTrue(combined.isColorGradeActive());
        assertEquals("FSR 1+FakeHDR+Deband+Color", combined.formatActivePipelineBadge());
        assertEquals("Vulkan: FSR 1+FakeHDR+Deband+Color (1.25 ms)",
                String.format(java.util.Locale.US, "Vulkan: %1$s (%2$.2f ms)",
                        combined.formatActivePipelineBadge(), 1.25f));
    }
}
