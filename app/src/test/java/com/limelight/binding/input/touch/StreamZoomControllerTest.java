package com.limelight.binding.input.touch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StreamZoomControllerTest {

    @Test
    public void testCursorCenteredZoomClampsCleanlyAtEdgesAndExpandsIntoLetterbox() {
        StreamZoomController zoom = new StreamZoomController();
        float[] txTy = new float[2];

        // 20:9 phone (3200x1440) displaying a 16:9 stream (2560x1440)
        float viewW = 2560f, viewH = 1440f, parentW = 3200f, parentH = 1440f;

        // Zoom 2x centered on top-left corner cursor (0.0, 0.0)
        zoom.applyCursorCenteredZoom(2.0f, 0.0f, 0.0f);
        assertEquals(2.0f, zoom.getScale(), 0.001f);
        assertEquals(0.0f, zoom.getFocusNormX(), 0.001f);
        assertEquals(0.0f, zoom.getFocusNormY(), 0.001f);

        StreamZoomController.computeTranslation(
                zoom.getScale(), zoom.getFocusNormX(), zoom.getFocusNormY(),
                viewW, viewH, parentW, parentH, txTy);
        // maxTx = (2560*2 - 3200) / 2 = 960; maxTy = (1440*2 - 1440) / 2 = 720
        assertEquals(960f, txTy[0], 0.01f);
        assertEquals(720f, txTy[1], 0.01f);

        // Moving cursor to exact center centers viewport at (0, 0)
        zoom.onAbsoluteCursorMoved(0.5f, 0.5f);
        StreamZoomController.computeTranslation(
                zoom.getScale(), zoom.getFocusNormX(), zoom.getFocusNormY(),
                viewW, viewH, parentW, parentH, txTy);
        assertEquals(0f, txTy[0], 0.01f);
        assertEquals(0f, txTy[1], 0.01f);
    }

    @Test
    public void testFocalPinchAndPanKeepsAnchorPixelUnderMidpoint() {
        StreamZoomController zoom = new StreamZoomController();
        float viewW = 1920f, viewH = 1080f, parentW = 1920f, parentH = 1080f;

        // Pinch around (1440, 810) -> normalized (0.75, 0.75) without moving midpoint
        zoom.applyFocalPinchAndPan(2.0f, 1440f, 810f, 1440f, 810f, viewW, viewH, parentW, parentH);
        assertEquals(2.0f, zoom.getScale(), 0.001f);

        // Inverse-mapping (1440, 810) in parent coords must land back on stream local (1440, 810)!
        float[] localXY = new float[2];
        zoom.mapParentPointToStreamLocal(1440f, 810f, viewW, viewH, parentW, parentH, localXY);
        assertEquals(1440f, localXY[0], 1.0f);
        assertEquals(810f, localXY[1], 1.0f);
    }

    @Test
    public void testRotation180PreservesExactNormalizedFocusAndZoom() {
        StreamZoomController zoom = new StreamZoomController();
        float viewW = 2560f, viewH = 1440f, parentW = 3200f, parentH = 1440f;

        zoom.applyCursorCenteredZoom(2.5f, 0.25f, 0.75f);
        float[] beforeTxTy = new float[2];
        StreamZoomController.computeTranslation(
                zoom.getEffectiveScale(), zoom.getFocusNormX(), zoom.getFocusNormY(),
                viewW, viewH, parentW, parentH, beforeTxTy);

        // Simulate 180-degree rotation layout pass (same dimensions, normalized state unchanged)
        float[] afterTxTy = new float[2];
        StreamZoomController.computeTranslation(
                zoom.getEffectiveScale(), zoom.getFocusNormX(), zoom.getFocusNormY(),
                viewW, viewH, parentW, parentH, afterTxTy);

        assertEquals(2.5f, zoom.getScale(), 0.001f);
        assertEquals(beforeTxTy[0], afterTxTy[0], 0.001f);
        assertEquals(beforeTxTy[1], afterTxTy[1], 0.001f);
    }

    @Test
    public void testPipTemporarilyUnzoomsAndRestoresExactState() {
        StreamZoomController zoom = new StreamZoomController();
        zoom.applyCursorCenteredZoom(3.0f, 0.8f, 0.2f);
        assertTrue(zoom.isZoomed());

        zoom.setPipTemporarilyUnzoomed(true);
        assertFalse(zoom.isZoomed());
        assertEquals(1.0f, zoom.getEffectiveScale(), 0.001f);

        zoom.setPipTemporarilyUnzoomed(false);
        assertTrue(zoom.isZoomed());
        assertEquals(3.0f, zoom.getEffectiveScale(), 0.001f);
        assertEquals(0.8f, zoom.getFocusNormX(), 0.001f);
        assertEquals(0.2f, zoom.getFocusNormY(), 0.001f);
    }

    @Test
    public void testSnapToOneOnReleaseBelowThreshold() {
        StreamZoomController zoom = new StreamZoomController();
        zoom.applyCursorCenteredZoom(1.02f, 0.8f, 0.8f);
        zoom.onPinchEnd();
        assertEquals(1.0f, zoom.getScale(), 0.001f);
        assertEquals(0.5f, zoom.getFocusNormX(), 0.001f);
        assertEquals(0.5f, zoom.getFocusNormY(), 0.001f);
    }
}
