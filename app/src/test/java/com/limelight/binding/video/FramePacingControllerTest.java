package com.limelight.binding.video;

import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FramePacingControllerTest {

    private static final long MS = 1_000_000L;

    @Test
    public void testRawModeUsesImmediateTimestampForSurfaceFlingerDrop() {
        FramePacingController controller = new FramePacingController(120);
        long now = 1000L * MS;
        FramePacingController.Decision decision = controller.decide(
                PreferenceConfiguration.FRAME_PACING_RAW, now, 3L * MS, 0);
        assertTrue(decision.renderImmediate);
        assertTrue("RAW mode must supply a positive timestamp <= now so SurfaceFlinger drops duplicates",
                decision.presentationTimeNs > 0L && decision.presentationTimeNs <= now);
    }

    @Test
    public void testStandardModesPreserveUpstreamBehavior() {
        FramePacingController controller = new FramePacingController(60);

        FramePacingController.Decision smooth = controller.decide(
                PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS, 500L * MS, 4L * MS, 0);
        assertFalse(smooth.renderImmediate);
        assertEquals(0L, smooth.presentationTimeNs);

        FramePacingController.Decision cap = controller.decide(
                PreferenceConfiguration.FRAME_PACING_CAP_FPS, 500L * MS, 4L * MS, 0);
        assertFalse(cap.renderImmediate);
        assertEquals(0L, cap.presentationTimeNs);

        FramePacingController.Decision minLat = controller.decide(
                PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, 500L * MS, 4L * MS, 0);
        assertFalse(minLat.renderImmediate);
        assertEquals(500L * MS, minLat.presentationTimeNs);
    }

    @Test
    public void testUltraLowLatencySteadyStreamUsesNonFutureBackshift() {
        FramePacingController controller = new FramePacingController(120); // 8.33 ms period
        long t = 10_000L * MS;
        FramePacingController.Decision last = null;
        for (int i = 0; i < 30; i++) {
            t += 8_333_333L + ((i % 2 == 0) ? 200_000L : -200_000L);
            last = controller.decide(
                    PreferenceConfiguration.FRAME_PACING_ULTRA_LOW_LATENCY,
                    t,
                    2_500_000L, // 2.5 ms decode
                    0);
        }
        assertFalse(last.renderImmediate);
        long backshiftNs = t - last.presentationTimeNs;
        assertTrue("ULL must never schedule in the future; backshift=" + backshiftNs, backshiftNs >= 0L);
        assertTrue("Expected tight backshift <= 1.05ms at 120Hz, got " + backshiftNs, backshiftNs <= 1_050_000L);
    }

    @Test
    public void testUltraLowLatencyWarpsImmediatelyOnBacklogOrHeavySpike() {
        FramePacingController controller = new FramePacingController(120); // 8.33 ms period
        long t = 10_000L * MS;

        // Backlog dropped in drain -> immediate warp with valid past-shifted PTS
        FramePacingController.Decision backlogDecision = controller.decide(
                PreferenceConfiguration.FRAME_PACING_ULTRA_LOW_LATENCY, t, 2L * MS, 1);
        assertTrue(backlogDecision.renderImmediate);
        assertTrue(backlogDecision.presentationTimeNs > 0L && backlogDecision.presentationTimeNs < t);

        // Reset and simulate heavy decode duration (> 75% of 8.33 ms budget = > 6.25 ms)
        controller.reset();
        FramePacingController.Decision spikeDecision = controller.decide(
                PreferenceConfiguration.FRAME_PACING_ULTRA_LOW_LATENCY, t + 10L * MS, 7L * MS, 0);
        assertTrue(spikeDecision.renderImmediate);
        assertTrue(spikeDecision.presentationTimeNs > 0L && spikeDecision.presentationTimeNs < (t + 10L * MS));
    }
}
