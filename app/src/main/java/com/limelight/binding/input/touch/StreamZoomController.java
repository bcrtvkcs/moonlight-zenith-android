package com.limelight.binding.input.touch;

import android.view.View;

/**
 * Pure normalized viewport zoom & pan controller for {@link com.limelight.ui.StreamView}.
 *
 * State is stored in rotation- and aspect-invariant normalized coordinates
 * ({@code scale}, {@code focusNormX}, {@code focusNormY} in {@code [0..1]}) so 180-degree
 * sensor rotations and foldable/window resizes preserve the exact zoomed region without reset.
 *
 * Supports three strict, non-overlapping modes:
 * 1. Touchpad + Remote Desktop Mouse Mode ON: cursor-centered zoom (no 2-finger pan during pinch;
 *    moving the mouse smoothly keeps the zoomed viewport centered on the exact host cursor).
 * 2. Touchpad + Remote Desktop Mouse Mode OFF (game mode): focal-point pinch + 2-finger pan
 *    (mouse movement never pans the camera).
 * 3. Direct Touchscreen mode: completely independent of Remote Desktop Mouse Mode; focal-point
 *    pinch + 2-finger pan + exact inverse screen-to-stream coordinate mapping.
 */
public final class StreamZoomController {

    public static final float MIN_SCALE = 1.0f;
    public static final float MAX_SCALE = 4.0f;
    public static final float SNAP_TO_ONE_THRESHOLD = 1.04f;

    private float scale = MIN_SCALE;
    private float focusNormX = 0.5f;
    private float focusNormY = 0.5f;
    private boolean pipTemporarilyUnzoomed = false;

    private final float[] scratchTxTy = new float[2];

    public float getScale() {
        return scale;
    }

    public float getEffectiveScale() {
        return pipTemporarilyUnzoomed ? MIN_SCALE : scale;
    }

    public boolean isZoomed() {
        return !pipTemporarilyUnzoomed && scale > 1.001f;
    }

    public float getFocusNormX() {
        return focusNormX;
    }

    public float getFocusNormY() {
        return focusNormY;
    }

    public boolean isPipTemporarilyUnzoomed() {
        return pipTemporarilyUnzoomed;
    }

    public void setPipTemporarilyUnzoomed(boolean inPip) {
        this.pipTemporarilyUnzoomed = inPip;
    }

    public void reset() {
        scale = MIN_SCALE;
        focusNormX = 0.5f;
        focusNormY = 0.5f;
    }

    /**
     * Mode 1 (Touchpad + Remote Desktop Mouse Mode ON):
     * Scales the viewport while strictly centering on the exact mirrored host cursor.
     * Ignores two-finger pan movement so the camera stays locked to the cursor.
     */
    public void applyCursorCenteredZoom(float scaleFactor, float cursorNormX, float cursorNormY) {
        if (Float.isNaN(scaleFactor) || Float.isInfinite(scaleFactor) || scaleFactor <= 0f) {
            return;
        }
        float nextScale = clamp(scale * scaleFactor, MIN_SCALE, MAX_SCALE);
        scale = nextScale;
        if (nextScale <= 1.0001f) {
            focusNormX = 0.5f;
            focusNormY = 0.5f;
        } else {
            focusNormX = clamp(cursorNormX, 0.0f, 1.0f);
            focusNormY = clamp(cursorNormY, 0.0f, 1.0f);
        }
    }

    /**
     * Updates the centered viewport focus when the absolute host cursor moves while zoomed in
     * (only call when Touchpad mode AND Remote Desktop Mouse Mode are both enabled).
     */
    public void onAbsoluteCursorMoved(float cursorNormX, float cursorNormY) {
        if (scale <= 1.0001f) {
            return;
        }
        focusNormX = clamp(cursorNormX, 0.0f, 1.0f);
        focusNormY = clamp(cursorNormY, 0.0f, 1.0f);
    }

    /**
     * Mode 2 (Touchpad + Game Mode) and Mode 3 (Direct Touchscreen Mode):
     * Zooms around the two-finger midpoint AND pans with midpoint travel.
     * All coordinates are in untransformed parent container space.
     */
    public void applyFocalPinchAndPan(float scaleFactor,
                                      float prevMidX, float prevMidY,
                                      float currMidX, float currMidY,
                                      float viewW, float viewH,
                                      float parentW, float parentH) {
        if (Float.isNaN(scaleFactor) || Float.isInfinite(scaleFactor) || scaleFactor <= 0f) {
            return;
        }
        if (viewW <= 0f || viewH <= 0f || parentW <= 0f || parentH <= 0f) {
            return;
        }

        float oldScale = scale;
        computeTranslation(oldScale, focusNormX, focusNormY, viewW, viewH, parentW, parentH, scratchTxTy);
        float oldTx = scratchTxTy[0];
        float oldTy = scratchTxTy[1];

        // Normalized stream coordinate currently positioned under prevMid in parent space
        float anchorNormX = 0.5f + (prevMidX - (parentW * 0.5f) - oldTx) / (viewW * oldScale);
        float anchorNormY = 0.5f + (prevMidY - (parentH * 0.5f) - oldTy) / (viewH * oldScale);

        float nextScale = clamp(oldScale * scaleFactor, MIN_SCALE, MAX_SCALE);
        scale = nextScale;
        if (nextScale <= 1.0001f) {
            focusNormX = 0.5f;
            focusNormY = 0.5f;
            return;
        }

        // Place that exact anchor pixel under currMid after applying nextScale
        float desiredTx = currMidX - (parentW * 0.5f) - (anchorNormX - 0.5f) * viewW * nextScale;
        float desiredTy = currMidY - (parentH * 0.5f) - (anchorNormY - 0.5f) * viewH * nextScale;

        float maxTx = Math.max(0f, (viewW * nextScale - parentW) * 0.5f);
        float maxTy = Math.max(0f, (viewH * nextScale - parentH) * 0.5f);
        float clampedTx = clamp(desiredTx, -maxTx, maxTx);
        float clampedTy = clamp(desiredTy, -maxTy, maxTy);

        focusNormX = clamp(0.5f - (clampedTx / (viewW * nextScale)), 0.0f, 1.0f);
        focusNormY = clamp(0.5f - (clampedTy / (viewH * nextScale)), 0.0f, 1.0f);
    }

    /**
     * Snaps tiny near-1.0x residual scale cleanly back to exact 1.0x on pinch release.
     */
    public void onPinchEnd() {
        if (scale < SNAP_TO_ONE_THRESHOLD) {
            reset();
        }
    }

    /**
     * Computes exact clamped pixel translation (tx, ty) for a centered {@code streamView}
     * inside its parent container. Expands cleanly into letterbox margins before clamping
     * so no empty void is ever exposed.
     */
    public static void computeTranslation(float scale,
                                          float focusNormX, float focusNormY,
                                          float viewW, float viewH,
                                          float parentW, float parentH,
                                          float[] outTxTy) {
        if (scale <= 1.0001f || viewW <= 0f || viewH <= 0f || parentW <= 0f || parentH <= 0f) {
            outTxTy[0] = 0f;
            outTxTy[1] = 0f;
            return;
        }
        float desiredTx = (0.5f - focusNormX) * viewW * scale;
        float desiredTy = (0.5f - focusNormY) * viewH * scale;
        float maxTx = Math.max(0f, (viewW * scale - parentW) * 0.5f);
        float maxTy = Math.max(0f, (viewH * scale - parentH) * 0.5f);
        outTxTy[0] = clamp(desiredTx, -maxTx, maxTx);
        outTxTy[1] = clamp(desiredTy, -maxTy, maxTy);
    }

    /**
     * Inverse-maps an untransformed parent-space touch point {@code (parentX, parentY)} into
     * stream-local pixel coordinates {@code [0..viewW, 0..viewH]} matching the zoomed video.
     */
    public void mapParentPointToStreamLocal(float parentX, float parentY,
                                            float viewW, float viewH,
                                            float parentW, float parentH,
                                            float[] outLocalXY) {
        float effScale = getEffectiveScale();
        computeTranslation(effScale, focusNormX, focusNormY, viewW, viewH, parentW, parentH, scratchTxTy);
        float tx = scratchTxTy[0];
        float ty = scratchTxTy[1];
        outLocalXY[0] = (viewW * 0.5f) + (parentX - (parentW * 0.5f) - tx) / effScale;
        outLocalXY[1] = (viewH * 0.5f) + (parentY - (parentH * 0.5f) - ty) / effScale;
    }

    /**
     * Applies the current normalized viewport state onto {@code streamView} using zero-copy
     * SurfaceFlinger hardware transforms (no buffer resize, no Vulkan swapchain recreation).
     */
    public void applyToView(View streamView, View parentView) {
        if (streamView == null || parentView == null) {
            return;
        }
        float viewW = streamView.getWidth();
        float viewH = streamView.getHeight();
        float parentW = parentView.getWidth();
        float parentH = parentView.getHeight();
        if (viewW <= 0f || viewH <= 0f || parentW <= 0f || parentH <= 0f) {
            return;
        }

        float effScale = getEffectiveScale();
        computeTranslation(effScale, focusNormX, focusNormY, viewW, viewH, parentW, parentH, scratchTxTy);

        streamView.setPivotX(viewW * 0.5f);
        streamView.setPivotY(viewH * 0.5f);
        streamView.setScaleX(effScale);
        streamView.setScaleY(effScale);
        streamView.setTranslationX(scratchTxTy[0]);
        streamView.setTranslationY(scratchTxTy[1]);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
