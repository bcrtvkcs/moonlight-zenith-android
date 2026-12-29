package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class VideoStatsTest {

    @Test
    public void testSubMillisecondDecodeAndDisplayedFrameAge() {
        VideoStats stats = new VideoStats();
        stats.recordDecodeTimeUs(2_400L);
        stats.recordDecodeTimeUs(2_600L);
        stats.recordDisplayedFrameAgeUs(6_100L);
        stats.recordDisplayedFrameAgeUs(6_900L);

        assertEquals(2.5f, stats.getAverageDecoderTimeMs(), 0.01f);
        assertEquals(6.5f, stats.getAverageDisplayedFrameAgeMs(), 0.01f);
    }

    @Test
    public void testDisplayedFrameAgeFallsBackToDecodeTimeWhenAbsent() {
        VideoStats stats = new VideoStats();
        stats.recordDecodeTimeUs(3_250L);

        assertEquals(3.25f, stats.getAverageDecoderTimeMs(), 0.01f);
        assertEquals(3.25f, stats.getAverageDisplayedFrameAgeMs(), 0.01f);
    }

    @Test
    public void testOutliersAreIgnored() {
        VideoStats stats = new VideoStats();
        stats.recordDecodeTimeUs(-500L);
        stats.recordDecodeTimeUs(1_500_000L);
        stats.recordDecodeTimeUs(4_000L);
        stats.recordDisplayedFrameAgeUs(-100L);
        stats.recordDisplayedFrameAgeUs(2_000_000L);
        stats.recordDisplayedFrameAgeUs(9_500L);

        assertEquals(4.0f, stats.getAverageDecoderTimeMs(), 0.01f);
        assertEquals(9.5f, stats.getAverageDisplayedFrameAgeMs(), 0.01f);
    }

    @Test
    public void testOnePercentLowFpsSteadyAndStutter() {
        VideoStats steady = new VideoStats();
        long frame120Ns = 8_333_333L;
        for (int i = 0; i < 120; i++) {
            steady.recordRenderIntervalNs(frame120Ns);
        }
        assertEquals(120.0f, steady.getOnePercentLowFps(), 0.2f);

        VideoStats stutter = new VideoStats();
        long frame60Ns = 16_666_667L;
        for (int i = 0; i < 99; i++) {
            stutter.recordRenderIntervalNs(frame60Ns);
        }
        // Single 50ms hitch in 100 frames => worst 1% is that 50ms frame => 20 FPS
        stutter.recordRenderIntervalNs(50_000_000L);
        assertEquals(20.0f, stutter.getOnePercentLowFps(), 0.1f);
    }

    @Test
    public void testWindowMergePreservesAllMetrics() {
        VideoStats first = new VideoStats();
        first.measurementStartTimestamp = 1000L;
        first.totalFrames = 60;
        first.totalFramesReceived = 60;
        first.totalFramesRendered = 60;
        first.recordDecodeTimeUs(2_000L);
        first.recordDisplayedFrameAgeUs(5_000L);
        for (int i = 0; i < 60; i++) {
            first.recordRenderIntervalNs(16_666_667L);
        }

        VideoStats second = new VideoStats();
        second.measurementStartTimestamp = 2000L;
        second.totalFrames = 60;
        second.totalFramesReceived = 60;
        second.totalFramesRendered = 60;
        second.recordDecodeTimeUs(4_000L);
        second.recordDisplayedFrameAgeUs(9_000L);
        for (int i = 0; i < 59; i++) {
            second.recordRenderIntervalNs(16_666_667L);
        }
        second.recordRenderIntervalNs(33_333_333L);

        VideoStats combined = new VideoStats(VideoStats.MAX_FRAME_INTERVAL_SAMPLES * 2);
        combined.add(first);
        combined.add(second);

        VideoStatsFps fps = combined.getFps(3000L);
        assertEquals(60.0f, fps.renderedFps, 0.1f);
        assertEquals(3.0f, combined.getAverageDecoderTimeMs(), 0.01f);
        assertEquals(7.0f, combined.getAverageDisplayedFrameAgeMs(), 0.01f);
        assertEquals(120, combined.getFrameIntervalSampleCount());
        // Worst 2 frames out of 120: 33.33ms + 16.67ms => avg 25ms => 40 FPS
        assertEquals(40.0f, fps.onePercentLowFps, 0.5f);

        VideoStats copy = new VideoStats();
        copy.copy(combined);
        assertEquals(combined.getAverageDecoderTimeMs(), copy.getAverageDecoderTimeMs(), 0.001f);
        assertEquals(combined.getAverageDisplayedFrameAgeMs(), copy.getAverageDisplayedFrameAgeMs(), 0.001f);
        assertEquals(combined.getOnePercentLowFps(), copy.getOnePercentLowFps(), 0.01f);

        copy.clear();
        assertEquals(0, copy.getFrameIntervalSampleCount());
        assertEquals(0f, copy.getOnePercentLowFps(), 0.001f);
    }

    @Test
    public void testSubMillisecondEndToEndLatencyAvoidsPerFrameTruncation() {
        VideoStats stats = new VideoStats();
        for (int i = 0; i < 10; i++) {
            stats.recordFrameReceived(600L); // 0.6 ms receive
            stats.recordTotalTimeUs(1_900L); // 1.9 ms decode (total 2.5 ms/frame)
        }
        assertEquals(2.5f, stats.getAverageEndToEndLatencyMs(), 0.01f);
    }
}
