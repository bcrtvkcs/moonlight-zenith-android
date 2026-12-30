package com.limelight.binding.input.touch;

/**
 * Pure, zero-allocation state machine that cleanly separates two-finger gestures
 * in untransformed screen coordinates:
 * - Horizontal & diagonal two-finger pinch/spread -> {@link Mode#PINCH_ZOOM}
 * - Vertical same-direction two-finger drag -> {@link Mode#SCROLL}
 * - Brief two-finger tap that lifts while {@link Mode#UNDECIDED} -> passes through as 2-finger right-click
 *
 * Also tracks post-gesture finger lift ({@link #isAwaitingAllPointersUp()}) so lifting one
 * finger 10-25 ms before the second after a pinch or scroll never causes cursor drift.
 */
public final class TwoFingerGestureArbitrator {

    public enum Mode {
        IDLE,
        UNDECIDED,
        PINCH_ZOOM,
        SCROLL
    }

    public static final class MoveResult {
        public Mode mode = Mode.IDLE;
        public boolean justLockedPinch;
        public boolean justLockedScroll;
        public float scaleFactor = 1.0f;
        public float prevMidX;
        public float prevMidY;
        public float currMidX;
        public float currMidY;
        public float scrollDeltaYPx;

        void reset(Mode m) {
            mode = m;
            justLockedPinch = false;
            justLockedScroll = false;
            scaleFactor = 1.0f;
            prevMidX = 0f;
            prevMidY = 0f;
            currMidX = 0f;
            currMidY = 0f;
            scrollDeltaYPx = 0f;
        }
    }

    private final float pinchSlopPx;
    private final float scrollSlopPx;

    private Mode mode = Mode.IDLE;
    private boolean pinchEnabled = true;
    private boolean scrollEnabled = true;
    private boolean awaitingAllPointersUp = false;

    private int pointerId0 = -1;
    private int pointerId1 = -1;

    private float startX0, startY0;
    private float startX1, startY1;
    private float startSpan;
    private float startSpanX;
    private float startMidX, startMidY;

    private float prevSpan;
    private float prevMidX, prevMidY;

    public TwoFingerGestureArbitrator(float density) {
        float safeDensity = Math.max(0.75f, density);
        this.pinchSlopPx = 18.0f * safeDensity;
        this.scrollSlopPx = 14.0f * safeDensity;
    }

    public Mode getMode() {
        return mode;
    }

    public boolean isActiveTwoFingerSession() {
        return mode != Mode.IDLE;
    }

    public boolean isAwaitingAllPointersUp() {
        return awaitingAllPointersUp;
    }

    public int getPointerId0() {
        return pointerId0;
    }

    public int getPointerId1() {
        return pointerId1;
    }

    public void onTwoFingerStart(int id0, float x0, float y0,
                                 int id1, float x1, float y1,
                                 boolean pinchEnabled, boolean scrollEnabled) {
        this.pinchEnabled = pinchEnabled;
        this.scrollEnabled = scrollEnabled;
        this.pointerId0 = id0;
        this.pointerId1 = id1;

        this.startX0 = x0;
        this.startY0 = y0;
        this.startX1 = x1;
        this.startY1 = y1;

        float dx = x1 - x0;
        float dy = y1 - y0;
        this.startSpan = (float) Math.hypot(dx, dy);
        this.startSpanX = Math.abs(dx);
        this.startMidX = (x0 + x1) * 0.5f;
        this.startMidY = (y0 + y1) * 0.5f;

        this.prevSpan = this.startSpan;
        this.prevMidX = this.startMidX;
        this.prevMidY = this.startMidY;

        if (!pinchEnabled && !scrollEnabled) {
            this.mode = Mode.IDLE;
        } else {
            this.mode = Mode.UNDECIDED;
        }
    }

    public void onTwoFingerMove(float x0, float y0, float x1, float y1, MoveResult out) {
        out.reset(mode);
        if (mode == Mode.IDLE) {
            return;
        }

        float dx = x1 - x0;
        float dy = y1 - y0;
        float currSpan = (float) Math.hypot(dx, dy);
        float currSpanX = Math.abs(dx);
        float currMidX = (x0 + x1) * 0.5f;
        float currMidY = (y0 + y1) * 0.5f;

        if (mode == Mode.UNDECIDED) {
            float spanDelta = Math.abs(currSpan - startSpan);
            float spanXDelta = Math.abs(currSpanX - startSpanX);
            float midDx = currMidX - startMidX;
            float midDy = currMidY - startMidY;
            float midDist = (float) Math.hypot(midDx, midDy);

            float vx0 = x0 - startX0;
            float vy0 = y0 - startY0;
            float vx1 = x1 - startX1;
            float vy1 = y1 - startY1;
            float dot = (vx0 * vx1) + (vy0 * vy1);

            // Horizontal or diagonal pinch/spread: require meaningful horizontal component in the
            // span change (or finger axis angle away from pure vertical) so vertical two-finger
            // scroll finger-spacing drift never triggers accidental zoom.
            boolean horizontalOrDiagonal = (spanXDelta >= spanDelta * 0.35f)
                    || (Math.abs(dx) >= Math.abs(dy) * 0.45f);

            boolean lockPinch = pinchEnabled
                    && spanDelta >= pinchSlopPx
                    && horizontalOrDiagonal
                    && (dot <= 0f || spanDelta > 0.65f * midDist);

            boolean lockScroll;
            if (scrollEnabled) {
                if (!pinchEnabled) {
                    lockScroll = Math.abs(midDy) >= scrollSlopPx;
                } else {
                    lockScroll = Math.abs(midDy) >= scrollSlopPx
                            && Math.abs(midDy) > 1.30f * spanDelta
                            && dot > 0f;
                }
            } else {
                lockScroll = false;
            }

            if (lockPinch) {
                mode = Mode.PINCH_ZOOM;
                out.mode = Mode.PINCH_ZOOM;
                out.justLockedPinch = true;
                // Anchor prevSpan/prevMid at the lock-in point so the very first zoom frame has no jump
                prevSpan = currSpan;
                prevMidX = currMidX;
                prevMidY = currMidY;
                out.scaleFactor = 1.0f;
                out.prevMidX = currMidX;
                out.prevMidY = currMidY;
                out.currMidX = currMidX;
                out.currMidY = currMidY;
                return;
            } else if (lockScroll) {
                mode = Mode.SCROLL;
                out.mode = Mode.SCROLL;
                out.justLockedScroll = true;
                // Deliver the accumulated initial vertical travel smoothly without a dead gap
                out.scrollDeltaYPx = currMidY - prevMidY;
                prevSpan = currSpan;
                prevMidX = currMidX;
                prevMidY = currMidY;
                return;
            } else {
                prevSpan = currSpan;
                prevMidX = currMidX;
                prevMidY = currMidY;
                out.mode = Mode.UNDECIDED;
                return;
            }
        }

        if (mode == Mode.PINCH_ZOOM) {
            out.mode = Mode.PINCH_ZOOM;
            out.scaleFactor = (prevSpan > 1.0f && currSpan > 1.0f) ? (currSpan / prevSpan) : 1.0f;
            out.prevMidX = prevMidX;
            out.prevMidY = prevMidY;
            out.currMidX = currMidX;
            out.currMidY = currMidY;
        } else if (mode == Mode.SCROLL) {
            out.mode = Mode.SCROLL;
            out.scrollDeltaYPx = currMidY - prevMidY;
        }

        prevSpan = currSpan;
        prevMidX = currMidX;
        prevMidY = currMidY;
    }

    /**
     * Called when pointer count drops below 2 (e.g. 2 -> 1) or climbs above 2 (2 -> 3).
     * Returns the mode that just ended.
     */
    public Mode onTwoFingerEnd(int remainingPointerCount) {
        Mode previousMode = mode;
        if (previousMode == Mode.PINCH_ZOOM || previousMode == Mode.SCROLL) {
            if (remainingPointerCount > 0) {
                awaitingAllPointersUp = true;
            }
        }
        mode = Mode.IDLE;
        pointerId0 = -1;
        pointerId1 = -1;
        return previousMode;
    }

    public void onAllPointersUp() {
        mode = Mode.IDLE;
        pointerId0 = -1;
        pointerId1 = -1;
        awaitingAllPointersUp = false;
    }

    public void reset() {
        onAllPointersUp();
    }
}
