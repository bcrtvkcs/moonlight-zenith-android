package com.limelight.binding.video;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DecoderWatchdogTest {

    private static final long SEC = 1_000_000_000L;
    private static final long MS = 1_000_000L;

    @Test
    public void testNormalPlaybackNeverTriggers() {
        DecoderWatchdog wd = new DecoderWatchdog();
        long t = 10 * SEC;
        for (int i = 0; i < 300; i++) {
            t += 16 * MS;
            wd.onInputFrameSubmitted(t);
            wd.onOutputFrameDequeued(t + 4 * MS);
            assertEquals(DecoderWatchdog.Action.NONE, wd.evaluate(t + 5 * MS, true, false));
        }
        assertEquals(0, wd.getTotalRecoveries());
    }

    @Test
    public void testIdleHostWithoutRecentInputDoesNotTrigger() {
        DecoderWatchdog wd = new DecoderWatchdog();
        long t = 10 * SEC;
        for (int i = 0; i < 10; i++) {
            wd.onInputFrameSubmitted(t + i * 16 * MS);
        }
        // 3 seconds later with no new input: host paused / disconnected, not a decoder freeze
        assertEquals(DecoderWatchdog.Action.NONE, wd.evaluate(t + 3 * SEC, true, false));
        assertEquals(0, wd.getTotalRecoveries());
    }

    @Test
    public void testBackgroundAndStoppingSuppressWatchdog() {
        DecoderWatchdog wd = new DecoderWatchdog();
        long t = 10 * SEC;
        for (int i = 0; i < 10; i++) {
            wd.onInputFrameSubmitted(t + i * 16 * MS);
        }
        long stallTime = t + 3 * SEC;
        wd.onInputActivity(stallTime - 10 * MS);

        assertEquals(DecoderWatchdog.Action.NONE, wd.evaluate(stallTime, false, false));
        assertEquals(DecoderWatchdog.Action.NONE, wd.evaluate(stallTime, true, true));
        assertEquals(0, wd.getTotalRecoveries());
    }

    @Test
    public void testStallEscalatesFromFlushToRestartAndHonorsCooldownAndReset() {
        DecoderWatchdog wd = new DecoderWatchdog(
                2 * SEC, 500 * MS, 4, 4 * SEC, 5);
        long t = 10 * SEC;

        // Queue 4 frames, then simulate input thread blocked waiting for free buffer
        for (int i = 0; i < 4; i++) {
            wd.onInputFrameSubmitted(t + i * 16 * MS);
        }
        long t1 = t + 2100 * MS;
        wd.onInputActivity(t1 - 10 * MS);

        // First stall triggers FLUSH
        assertEquals(DecoderWatchdog.Action.FLUSH, wd.evaluate(t1, true, false));
        assertEquals(1, wd.getTotalRecoveries());

        // Immediately submitting more frames within cooldown must not retrigger
        for (int i = 0; i < 5; i++) {
            wd.onInputFrameSubmitted(t1 + (i + 1) * 16 * MS);
        }
        long duringCooldown = t1 + 2500 * MS;
        wd.onInputActivity(duringCooldown - 10 * MS);
        assertEquals(DecoderWatchdog.Action.NONE, wd.evaluate(duringCooldown, true, false));

        // After cooldown expires with still no output, second consecutive stall escalates to RESTART
        long afterCooldown = t1 + 4100 * MS;
        wd.onInputActivity(afterCooldown - 10 * MS);
        assertEquals(DecoderWatchdog.Action.RESTART, wd.evaluate(afterCooldown, true, false));
        assertEquals(2, wd.getTotalRecoveries());

        // A valid output frame resets consecutive stall counter so a much later stall starts at FLUSH again
        long recovered = afterCooldown + 500 * MS;
        wd.onOutputFrameDequeued(recovered);
        for (int i = 0; i < 4; i++) {
            wd.onInputFrameSubmitted(recovered + (i + 1) * 16 * MS);
        }
        long laterStall = afterCooldown + 4500 * MS;
        wd.onInputActivity(laterStall - 10 * MS);
        assertEquals(DecoderWatchdog.Action.FLUSH, wd.evaluate(laterStall, true, false));
        assertEquals(3, wd.getTotalRecoveries());
    }

    @Test
    public void testMaxRecoveriesCapStopsTriggering() {
        DecoderWatchdog wd = new DecoderWatchdog(
                1 * SEC, 500 * MS, 4, 1 * SEC, 2);
        long t = 10 * SEC;

        for (int round = 0; round < 3; round++) {
            long base = t + round * 3 * SEC;
            for (int i = 0; i < 4; i++) {
                wd.onInputFrameSubmitted(base + i * 16 * MS);
            }
            long evalTime = base + 1200 * MS;
            wd.onInputActivity(evalTime - 10 * MS);
            DecoderWatchdog.Action action = wd.evaluate(evalTime, true, false);
            if (round == 0) {
                assertEquals(DecoderWatchdog.Action.FLUSH, action);
            } else if (round == 1) {
                assertEquals(DecoderWatchdog.Action.RESTART, action);
            } else {
                assertEquals(DecoderWatchdog.Action.NONE, action);
            }
        }
        assertEquals(2, wd.getTotalRecoveries());
    }

    @Test
    public void testInputStarvationEscalatesFromFlushToRestart() {
        DecoderWatchdog wd = new DecoderWatchdog(2 * SEC, 500 * MS, 4, 4 * SEC, 5);
        long t = 10 * SEC;
        assertEquals(DecoderWatchdog.Action.FLUSH, wd.onInputStarvationTimeout(t));
        assertEquals(DecoderWatchdog.Action.RESTART, wd.onInputStarvationTimeout(t + 3 * SEC));
        wd.onOutputFrameDequeued(t + 4 * SEC);
        assertEquals(DecoderWatchdog.Action.FLUSH, wd.onInputStarvationTimeout(t + 10 * SEC));
    }
}
