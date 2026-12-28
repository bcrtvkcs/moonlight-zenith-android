package com.limelight.binding.input;

/**
 * Scales relative mouse deltas with fractional remainder accumulation so high-rate
 * touch/mouse updates do not lose sub-pixel movement or drift away from the target speed.
 */
public class MouseSpeedScaler {
    public static final int MIN_SPEED_TENTHS = 2;      // 0.2x
    public static final int MAX_SPEED_TENTHS = 30;     // 3.0x
    public static final int DEFAULT_SPEED_TENTHS = 10; // 1.0x
    public static final double SPEED_DIVISOR = 10.0;

    private double remainderX = 0.0;
    private double remainderY = 0.0;

    public static double multiplierFromTenths(int speedTenths) {
        int clamped = Math.max(MIN_SPEED_TENTHS, Math.min(MAX_SPEED_TENTHS, speedTenths));
        return clamped / SPEED_DIVISOR;
    }

    /**
     * Computes the per-axis scale factor for touchscreen trackpad movement such that
     * {@code speedMultiplier == 1.0} produces 1:1 finger-to-cursor movement on screen.
     *
     * <ul>
     *   <li>In remote desktop mouse mode ({@code absoluteMouseMode == true}), deltas are passed
     *       to {@code sendMouseMoveAsMousePosition} with {@code viewDimension} as the reference
     *       plane, so a factor of {@code 1.0} maps 1 view pixel to 1 view pixel of host cursor
     *       displacement regardless of stream or desktop resolution.</li>
     *   <li>In standard relative mouse mode ({@code absoluteMouseMode == false}), raw relative
     *       host deltas are sent via {@code sendMouseMove}. Scaling by
     *       {@code streamDimension / viewDimension} maps dragging across the full stream view
     *       to traversing the full stream resolution (1:1 on screen at {@code 1.0x}).</li>
     * </ul>
     */
    public static double computeTouchScaleFactor(int streamDimension,
                                                 int viewDimension,
                                                 boolean absoluteMouseMode,
                                                 double speedMultiplier) {
        if (viewDimension <= 0 || speedMultiplier <= 0.0) {
            return 0.0;
        }

        if (absoluteMouseMode) {
            return speedMultiplier;
        }

        int effectiveStreamDim = streamDimension > 0 ? streamDimension : viewDimension;
        return (effectiveStreamDim / (double) viewDimension) * speedMultiplier;
    }

    public short scaleX(double rawDelta, double factor) {
        if (rawDelta == 0.0 || factor <= 0.0) {
            return 0;
        }

        double scaled = rawDelta * factor + remainderX;
        long rounded = Math.round(scaled);
        if (rounded > Short.MAX_VALUE) {
            remainderX = 0.0;
            return Short.MAX_VALUE;
        }
        if (rounded < Short.MIN_VALUE) {
            remainderX = 0.0;
            return Short.MIN_VALUE;
        }

        remainderX = scaled - rounded;
        return (short) rounded;
    }

    public short scaleY(double rawDelta, double factor) {
        if (rawDelta == 0.0 || factor <= 0.0) {
            return 0;
        }

        double scaled = rawDelta * factor + remainderY;
        long rounded = Math.round(scaled);
        if (rounded > Short.MAX_VALUE) {
            remainderY = 0.0;
            return Short.MAX_VALUE;
        }
        if (rounded < Short.MIN_VALUE) {
            remainderY = 0.0;
            return Short.MIN_VALUE;
        }

        remainderY = scaled - rounded;
        return (short) rounded;
    }

    public void reset() {
        remainderX = 0.0;
        remainderY = 0.0;
    }
}
