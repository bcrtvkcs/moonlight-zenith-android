package com.limelight.binding.input;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ControllerHandlerMathTest {

    @Test
    public void testMaxUnsignedTriggerHandlesFullPressAbove127() {
        // Full trigger pull 0xFF (-1 signed) must beat light pull 0x05 (5 signed)
        assertEquals((byte) 0xFF, ControllerHandler.maxUnsignedTrigger((byte) 0x05, (byte) 0xFF));
        assertEquals((byte) 0xFF, ControllerHandler.maxUnsignedTrigger((byte) 0xFF, (byte) 0x05));
        assertEquals((byte) 0x80, ControllerHandler.maxUnsignedTrigger((byte) 0x7F, (byte) 0x80));
        assertEquals((byte) 0x40, ControllerHandler.maxUnsignedTrigger((byte) 0x00, (byte) 0x40));
    }

    @Test
    public void testMaxByMagnitudeHandlesOppositeSignedSticksWithoutBitwiseCorruption() {
        // Previously `leftStickX |= maxByMagnitude(...)` turned (-1 | +32767) into -1.
        // Verify direct magnitude selection preserves the larger axis and handles Short.MIN_VALUE safely.
        assertEquals((short) 32767, ControllerHandler.maxByMagnitude((short) -1, (short) 32767));
        assertEquals((short) -32768, ControllerHandler.maxByMagnitude((short) 32767, Short.MIN_VALUE));
        assertEquals((short) -12000, ControllerHandler.maxByMagnitude((short) 5000, (short) -12000));
    }
}
