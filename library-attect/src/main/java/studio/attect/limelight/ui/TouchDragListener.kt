package studio.attect.limelight.ui

import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import android.view.WindowInsets
import kotlin.math.abs

class TouchDragListener : OnTouchListener {
    private var lastX = 0f
    private var lastY = 0f
    private var pressDownX = 0f
    private var pressDownY = 0f
    private var isClick = true
    private var pressDownTime: Long = 0

    var hasUserDragged: Boolean = false
        private set

    data class SafeBounds(
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float
    )

    fun computeSafeBounds(v: View): SafeBounds {
        val parent = v.parent as? View ?: return SafeBounds(0f, 0f, 0f, 0f)
        val parentW = parent.width.toFloat()
        val parentH = parent.height.toFloat()
        val viewW = if (v.width > 0) v.width.toFloat() else v.measuredWidth.toFloat()
        val viewH = if (v.height > 0) v.height.toFloat() else v.measuredHeight.toFloat()
        val marginPx = (8f * v.resources.displayMetrics.density)

        var insetLeft = 0f
        var insetTop = 0f
        var insetRight = 0f
        var insetBottom = 0f
        val rootInsets = v.rootWindowInsets
        if (rootInsets != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val safe = rootInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars()
                )
                insetLeft = safe.left.toFloat()
                insetTop = safe.top.toFloat()
                insetRight = safe.right.toFloat()
                insetBottom = safe.bottom.toFloat()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                rootInsets.displayCutout?.let { cutout ->
                    insetLeft = cutout.safeInsetLeft.toFloat()
                    insetTop = cutout.safeInsetTop.toFloat()
                    insetRight = cutout.safeInsetRight.toFloat()
                    insetBottom = cutout.safeInsetBottom.toFloat()
                }
            }
        }

        val minX = insetLeft + marginPx
        val minY = insetTop + marginPx
        val maxX = (parentW - viewW - insetRight - marginPx).coerceAtLeast(minX)
        val maxY = (parentH - viewH - insetBottom - marginPx).coerceAtLeast(minY)
        return SafeBounds(minX, minY, maxX, maxY)
    }

    fun setAutomaticPosition(v: View, desiredX: Float, desiredY: Float) {
        if (hasUserDragged) return
        val bounds = computeSafeBounds(v)
        val targetX = desiredX.coerceIn(bounds.minX, bounds.maxX)
        val targetY = desiredY.coerceIn(bounds.minY, bounds.maxY)
        v.translationX = targetX - v.left
        v.translationY = targetY - v.top
    }

    fun clampToSafeBounds(v: View) {
        val parent = v.parent as? View ?: return
        if (parent.width <= 0 || parent.height <= 0 || v.width <= 0 || v.height <= 0) return
        val bounds = computeSafeBounds(v)
        val curX = v.left + v.translationX
        val curY = v.top + v.translationY
        v.translationX = curX.coerceIn(bounds.minX, bounds.maxX) - v.left
        v.translationY = curY.coerceIn(bounds.minY, bounds.maxY) - v.top
    }

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        val touchSlop = 12f * v.resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.rawX
                lastY = event.rawY
                pressDownX = event.rawX
                pressDownY = event.rawY
                pressDownTime = System.currentTimeMillis()
                isClick = true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isClick && (abs(event.rawX - pressDownX) + abs(event.rawY - pressDownY) > touchSlop)) {
                    isClick = false
                    hasUserDragged = true
                }

                val deltaX = event.rawX - lastX
                val deltaY = event.rawY - lastY
                val bounds = computeSafeBounds(v)
                val nextX = (v.left + v.translationX + deltaX).coerceIn(bounds.minX, bounds.maxX)
                val nextY = (v.top + v.translationY + deltaY).coerceIn(bounds.minY, bounds.maxY)
                v.translationX = nextX - v.left
                v.translationY = nextY - v.top

                lastX = event.rawX
                lastY = event.rawY
            }

            MotionEvent.ACTION_UP -> if (isClick) {
                if (System.currentTimeMillis() - pressDownTime > 2000) {
                    v.performLongClick()
                } else {
                    v.performClick()
                }
            }
        }
        return true
    }
}
