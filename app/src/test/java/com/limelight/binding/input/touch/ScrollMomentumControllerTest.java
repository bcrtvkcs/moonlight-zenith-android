package com.limelight.binding.input.touch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ScrollMomentumControllerTest {

    @Test
    public void testLiftoffArtifactInFinal10msDoesNotKillReleaseVelocity() {
        ScrollMomentumController.Physics physics = new ScrollMomentumController.Physics();
        long t = 1000L;
        // Fast downward flick: 40 units every 16ms (~2500 units/sec)
        physics.recordSample(t, 40f);
        physics.recordSample(t + 16, 40f);
        physics.recordSample(t + 32, 40f);
        physics.recordSample(t + 48, 40f);
        // Asymmetric lift-off stutter in final 8 ms: tiny opposite jitter
        physics.recordSample(t + 56, -2f);

        assertTrue(physics.startFling(t + 60));
        assertTrue("Expected strong positive release velocity, got " + physics.getVelocityUnitsPerSec(),
                physics.getVelocityUnitsPerSec() > 1500.0);
    }

    @Test
    public void testStaleHoldBeforeLiftProducesZeroMomentum() {
        ScrollMomentumController.Physics physics = new ScrollMomentumController.Physics();
        physics.recordSample(1000L, 50f);
        physics.recordSample(1016L, 50f);

        // User held fingers still for 100 ms before lifting -> no coasting
        assertFalse(physics.startFling(1116L));
        assertFalse(physics.isActive());
    }

    @Test
    public void testExponentialDecayTotalDistanceIsIndependentOfDisplayRefreshRate() {
        long total60Hz = simulateFullFling(16_666_667L);
        long total120Hz = simulateFullFling(8_333_333L);
        long total144Hz = simulateFullFling(6_944_444L);

        assertTrue("Expected meaningful scroll distance", total60Hz > 300);
        // All refresh rates must integrate to the same physical distance within ~2%
        assertEquals(total60Hz, total120Hz, total60Hz * 0.03);
        assertEquals(total60Hz, total144Hz, total60Hz * 0.03);
    }

    @Test
    public void testCancelImmediatelyStopsMomentumForNewScroll() {
        ScrollMomentumController.Physics physics = new ScrollMomentumController.Physics();
        physics.recordSample(1000L, -60f);
        physics.recordSample(1016L, -60f);
        physics.recordSample(1032L, -60f);

        assertTrue(physics.startFling(1040L));
        assertTrue(physics.isActive());

        short firstStep = physics.step(8_333_333L);
        assertTrue(firstStep < 0);

        // New 2-finger scroll starts -> immediate cancel
        physics.cancel();
        assertFalse(physics.isActive());
        assertEquals(0, physics.step(8_333_333L));
    }

    private static long simulateFullFling(long frameDtNs) {
        ScrollMomentumController.Physics physics = new ScrollMomentumController.Physics();
        physics.recordSample(1000L, 45f);
        physics.recordSample(1016L, 45f);
        physics.recordSample(1032L, 45f);
        physics.recordSample(1048L, 45f);
        assertTrue(physics.startFling(1060L));

        long total = 0;
        int guard = 0;
        while (physics.isActive() && guard++ < 500) {
            total += physics.step(frameDtNs);
        }
        assertFalse("Fling must terminate cleanly", physics.isActive());
        return total;
    }
}
