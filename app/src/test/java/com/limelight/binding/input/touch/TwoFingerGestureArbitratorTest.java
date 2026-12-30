package com.limelight.binding.input.touch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TwoFingerGestureArbitratorTest {

    @Test
    public void testHorizontalSpreadLocksPinchZoom() {
        TwoFingerGestureArbitrator arb = new TwoFingerGestureArbitrator(2.0f); // pinchSlop = 36px
        TwoFingerGestureArbitrator.MoveResult res = new TwoFingerGestureArbitrator.MoveResult();

        arb.onTwoFingerStart(0, 400f, 500f, 1, 600f, 500f, true, true);
        assertEquals(TwoFingerGestureArbitrator.Mode.UNDECIDED, arb.getMode());

        // Small jitter below slop stays UNDECIDED
        arb.onTwoFingerMove(395f, 500f, 605f, 500f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.UNDECIDED, res.mode);

        // Spread horizontally past 36px -> locks PINCH_ZOOM
        arb.onTwoFingerMove(370f, 500f, 630f, 500f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.PINCH_ZOOM, res.mode);
        assertTrue(res.justLockedPinch);
        assertEquals(1.0f, res.scaleFactor, 0.001f);

        // Subsequent spread reports exact scaleFactor (span 260 -> 390 = 1.5x)
        arb.onTwoFingerMove(305f, 500f, 695f, 500f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.PINCH_ZOOM, res.mode);
        assertFalse(res.justLockedPinch);
        assertEquals(1.5f, res.scaleFactor, 0.01f);
    }

    @Test
    public void testDiagonalPinchLocksPinchZoom() {
        TwoFingerGestureArbitrator arb = new TwoFingerGestureArbitrator(2.0f);
        TwoFingerGestureArbitrator.MoveResult res = new TwoFingerGestureArbitrator.MoveResult();

        arb.onTwoFingerStart(0, 400f, 400f, 1, 600f, 600f, true, true);
        // Pinch inward diagonally
        arb.onTwoFingerMove(440f, 440f, 560f, 560f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.PINCH_ZOOM, res.mode);
        assertTrue(res.justLockedPinch);
    }

    @Test
    public void testVerticalTwoFingerDragLocksScrollNotZoom() {
        TwoFingerGestureArbitrator arb = new TwoFingerGestureArbitrator(2.0f); // scrollSlop = 28px
        TwoFingerGestureArbitrator.MoveResult res = new TwoFingerGestureArbitrator.MoveResult();

        // Side-by-side fingers moving down together with slight spacing wobble
        arb.onTwoFingerStart(0, 400f, 500f, 1, 600f, 500f, true, true);
        arb.onTwoFingerMove(402f, 540f, 604f, 544f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.SCROLL, res.mode);
        assertTrue(res.justLockedScroll);
        assertEquals(42f, res.scrollDeltaYPx, 0.5f);

        // Continues scrolling smoothly
        arb.onTwoFingerMove(402f, 570f, 604f, 574f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.SCROLL, res.mode);
        assertFalse(res.justLockedScroll);
        assertEquals(30f, res.scrollDeltaYPx, 0.5f);
    }

    @Test
    public void testQuickTwoFingerTapRemainsUndecidedForRightClick() {
        TwoFingerGestureArbitrator arb = new TwoFingerGestureArbitrator(2.0f);
        TwoFingerGestureArbitrator.MoveResult res = new TwoFingerGestureArbitrator.MoveResult();

        arb.onTwoFingerStart(0, 400f, 500f, 1, 550f, 500f, true, true);
        arb.onTwoFingerMove(403f, 504f, 552f, 503f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.UNDECIDED, res.mode);

        // Lifting while UNDECIDED must NOT trigger post-gesture suppression
        TwoFingerGestureArbitrator.Mode ended = arb.onTwoFingerEnd(1);
        assertEquals(TwoFingerGestureArbitrator.Mode.UNDECIDED, ended);
        assertFalse(arb.isAwaitingAllPointersUp());
    }

    @Test
    public void testAsymmetricLiftAfterScrollSuppressesResidualSingleFingerDrift() {
        TwoFingerGestureArbitrator arb = new TwoFingerGestureArbitrator(2.0f);
        TwoFingerGestureArbitrator.MoveResult res = new TwoFingerGestureArbitrator.MoveResult();

        arb.onTwoFingerStart(0, 400f, 500f, 1, 600f, 500f, true, true);
        arb.onTwoFingerMove(400f, 550f, 600f, 550f, res);
        assertEquals(TwoFingerGestureArbitrator.Mode.SCROLL, res.mode);

        // One finger lifts first (remaining = 1) -> must await all pointers up
        assertEquals(TwoFingerGestureArbitrator.Mode.SCROLL, arb.onTwoFingerEnd(1));
        assertTrue(arb.isAwaitingAllPointersUp());

        // Final finger lifts -> clears suppression cleanly
        arb.onAllPointersUp();
        assertFalse(arb.isAwaitingAllPointersUp());
        assertEquals(TwoFingerGestureArbitrator.Mode.IDLE, arb.getMode());
    }
}
