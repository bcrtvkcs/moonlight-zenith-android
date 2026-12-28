package com.limelight.binding.input;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MouseSpeedScalerTest {

    @Test
    public void testMultiplierFromTenthsClampsAndScales() {
        assertEquals(0.2, MouseSpeedScaler.multiplierFromTenths(0), 1e-9);
        assertEquals(0.2, MouseSpeedScaler.multiplierFromTenths(2), 1e-9);
        assertEquals(0.5, MouseSpeedScaler.multiplierFromTenths(5), 1e-9);
        assertEquals(1.0, MouseSpeedScaler.multiplierFromTenths(10), 1e-9);
        assertEquals(1.7, MouseSpeedScaler.multiplierFromTenths(17), 1e-9);
        assertEquals(3.0, MouseSpeedScaler.multiplierFromTenths(30), 1e-9);
        assertEquals(3.0, MouseSpeedScaler.multiplierFromTenths(50), 1e-9);
    }

    @Test
    public void testTouch1To1RelativeModeMatchesStreamResolution() {
        // 2560x1440 stream displayed on a 1920x1080 StreamView at default 1.0x
        double xFactor = MouseSpeedScaler.computeTouchScaleFactor(2560, 1920, false, 1.0);
        double yFactor = MouseSpeedScaler.computeTouchScaleFactor(1440, 1080, false, 1.0);

        MouseSpeedScaler scaler = new MouseSpeedScaler();
        int totalHostX = 0;
        int totalHostY = 0;
        // Drag 1 pixel at a time across the full StreamView (1920 x 1080)
        for (int i = 0; i < 1920; i++) {
            totalHostX += scaler.scaleX(1, xFactor);
        }
        for (int i = 0; i < 1080; i++) {
            totalHostY += scaler.scaleY(1, yFactor);
        }

        // Exact 1:1 traversal of the full 2560x1440 host stream
        assertEquals(2560, totalHostX);
        assertEquals(1440, totalHostY);
    }

    @Test
    public void testTouch1To1RelativeModeUltrawideNon16By9() {
        // Native 2400x1080 phone streaming at 2400x1080 at default 1.0x
        double xFactor = MouseSpeedScaler.computeTouchScaleFactor(2400, 2400, false, 1.0);
        double yFactor = MouseSpeedScaler.computeTouchScaleFactor(1080, 1080, false, 1.0);

        assertEquals(1.0, xFactor, 1e-9);
        assertEquals(1.0, yFactor, 1e-9);
    }

    @Test
    public void testTouch1To1AbsoluteMouseModeMatchesViewPixelsDirectly() {
        // Remote desktop mouse mode passes viewWidth/viewHeight as reference dimensions,
        // so 1.0x must scale 1:1 with view pixels regardless of stream resolution (e.g. 4K on 1080p view).
        double xFactor = MouseSpeedScaler.computeTouchScaleFactor(3840, 1920, true, 1.0);
        double yFactor = MouseSpeedScaler.computeTouchScaleFactor(2160, 1080, true, 1.0);
        assertEquals(1.0, xFactor, 1e-9);
        assertEquals(1.0, yFactor, 1e-9);

        // At 1.5x speed, dragging 100 view pixels emits 150 reference units
        double fastFactor = MouseSpeedScaler.computeTouchScaleFactor(3840, 1920, true, 1.5);
        MouseSpeedScaler scaler = new MouseSpeedScaler();
        int total = 0;
        for (int i = 0; i < 100; i++) {
            total += scaler.scaleX(1, fastFactor);
        }
        assertEquals(150, total);
    }

    @Test
    public void testFractionalAccumulatorPreservesPrecisionForSlowAndFastMultipliers() {
        // 0.2x speed over 100 single-pixel events must emit exactly 20 pixels (not 0 or 50)
        MouseSpeedScaler slowScaler = new MouseSpeedScaler();
        int slowTotal = 0;
        for (int i = 0; i < 100; i++) {
            slowTotal += slowScaler.scaleX(1, 0.2);
        }
        assertEquals(20, slowTotal);

        // 0.6x speed over 100 single-pixel events must emit exactly 60 pixels (not 100)
        MouseSpeedScaler midScaler = new MouseSpeedScaler();
        int midTotal = 0;
        for (int i = 0; i < 100; i++) {
            midTotal += midScaler.scaleX(1, 0.6);
        }
        assertEquals(60, midTotal);

        // Negative movement symmetry at 0.6x
        MouseSpeedScaler negScaler = new MouseSpeedScaler();
        int negTotal = 0;
        for (int i = 0; i < 100; i++) {
            negTotal += negScaler.scaleY(-1, 0.6);
        }
        assertEquals(-60, negTotal);

        // 2.3x speed over 100 single-pixel events must emit exactly 230 pixels
        MouseSpeedScaler fastScaler = new MouseSpeedScaler();
        int fastTotal = 0;
        for (int i = 0; i < 100; i++) {
            fastTotal += fastScaler.scaleX(1, 2.3);
        }
        assertEquals(230, fastTotal);
    }

    @Test
    public void testReversingDirectionHasZeroNetDrift() {
        MouseSpeedScaler scaler = new MouseSpeedScaler();
        int net = 0;
        for (int i = 0; i < 37; i++) {
            net += scaler.scaleX(1, 0.7);
        }
        for (int i = 0; i < 37; i++) {
            net += scaler.scaleX(-1, 0.7);
        }
        assertEquals(0, net);
    }

    @Test
    public void testZeroAndOverflowSafety() {
        assertEquals(0.0, MouseSpeedScaler.computeTouchScaleFactor(1920, 0, false, 1.0), 1e-9);
        assertEquals(0.0, MouseSpeedScaler.computeTouchScaleFactor(1920, 1080, false, 0.0), 1e-9);

        MouseSpeedScaler scaler = new MouseSpeedScaler();
        assertEquals(Short.MAX_VALUE, scaler.scaleX(20000, 3.0));
        assertEquals(Short.MIN_VALUE, scaler.scaleY(-20000, 3.0));
        // Remainder cleared on clamp, next small move behaves normally
        assertEquals(3, scaler.scaleX(1, 3.0));
    }
}
