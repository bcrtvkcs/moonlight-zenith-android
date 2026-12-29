package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AdpfHintHelperTest {

    @Test
    public void testComputeTargetWorkDurationStandardRates() {
        assertEquals(16_666_666L, AdpfHintHelper.computeTargetWorkDurationNanos(60));
        assertEquals(8_333_333L, AdpfHintHelper.computeTargetWorkDurationNanos(120));
        assertEquals(6_944_444L, AdpfHintHelper.computeTargetWorkDurationNanos(144));
        assertEquals(6_060_606L, AdpfHintHelper.computeTargetWorkDurationNanos(165));
    }

    @Test
    public void testComputeTargetWorkDurationClampsExtremeFps() {
        assertEquals(50_000_000L, AdpfHintHelper.computeTargetWorkDurationNanos(0));
        assertEquals(50_000_000L, AdpfHintHelper.computeTargetWorkDurationNanos(10));
        assertEquals(4_166_666L, AdpfHintHelper.computeTargetWorkDurationNanos(240));
        assertEquals(4_166_666L, AdpfHintHelper.computeTargetWorkDurationNanos(500));
    }

    @Test
    public void testClampWorkDurationProtectsAgainstZeroAndSpikes() {
        long target120Hz = AdpfHintHelper.computeTargetWorkDurationNanos(120);
        assertEquals(AdpfHintHelper.MIN_ACTUAL_WORK_DURATION_NS,
                AdpfHintHelper.clampWorkDurationNanos(0L, target120Hz));
        assertEquals(AdpfHintHelper.MIN_ACTUAL_WORK_DURATION_NS,
                AdpfHintHelper.clampWorkDurationNanos(-500L, target120Hz));
        assertEquals(AdpfHintHelper.MIN_ACTUAL_WORK_DURATION_NS,
                AdpfHintHelper.clampWorkDurationNanos(50_000L, target120Hz));
        assertEquals(5_200_000L,
                AdpfHintHelper.clampWorkDurationNanos(5_200_000L, target120Hz));
        assertEquals(target120Hz * 4L,
                AdpfHintHelper.clampWorkDurationNanos(250_000_000L, target120Hz));
    }
}
