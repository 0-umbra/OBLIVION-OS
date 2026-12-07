package com.oblivion.os.input

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/** A sibling of the desktop view: the real touchpad gesture never enters the desktop's touch stream. */
class VirtualMouseView(context: Context, private val desktop: View) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cursor: VirtualCursor? = null
    private var held = false
    private var downTime = 0L
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var multi = false
    private var rightClicked = false
    private val density = resources.displayMetrics.density
    private val pad: RectF get() = RectF(width - 166 * density, height - 154 * density, width - 8 * density, height - 56 * density)
    private val dragButton: RectF get() = RectF(width - 166 * density, height - 54 * density, width - 8 * density, height - 8 * density)
    private val longPress = Runnable {
        if (!moved && !multi && !held) { rightClicked = true; sendClick(true); performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
    }

    init { isFocusable = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; contentDescription = "Virtual touchpad. Tap to click, long press for right click, two fingers to scroll, drag button to hold or release." }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cursor = (cursor ?: VirtualCursor(w * .5f, h * .5f)).move(0f, 0f, w.toFloat(), h.toFloat())
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = Color.argb(205, 27, 31, 48); canvas.drawRoundRect(pad, 10 * density, 10 * density, paint)
        paint.color = Color.argb(210, 146, 156, 197); paint.style = Paint.Style.STROKE; paint.strokeWidth = density; canvas.drawRoundRect(pad, 10 * density, 10 * density, paint); paint.style = Paint.Style.FILL
        paint.color = Color.rgb(65, 71, 104); canvas.drawRoundRect(dragButton, 8 * density, 8 * density, paint)
        paint.color = Color.WHITE; paint.textSize = 13 * density
        canvas.drawText("TOUCHPAD", pad.left + 10 * density, pad.top + 22 * density, paint)
        canvas.drawText(if (held) "Release drag" else "Hold to drag", dragButton.left + 12 * density, dragButton.centerY() + 5 * density, paint)
        val point = cursor ?: return
        val path = Path().apply { moveTo(point.x, point.y); lineTo(point.x, point.y + 25 * density); lineTo(point.x + 7 * density, point.y + 19 * density); lineTo(point.x + 13 * density, point.y + 31 * density); lineTo(point.x + 17 * density, point.y + 29 * density); lineTo(point.x + 11 * density, point.y + 17 * density); lineTo(point.x + 21 * density, point.y + 17 * density); close() }
        paint.color = Color.BLACK; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * density; canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL; paint.color = Color.WHITE; canvas.drawPath(path, paint)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // A physical mouse remains a normal desktop input, not a touchpad gesture.
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dragButton.contains(event.x, event.y)) { toggleDrag(); return true }
                if (!pad.contains(event.x, event.y)) return false
                startX = event.x; startY = event.y; lastX = event.x; lastY = event.y
                moved = false; multi = false; rightClicked = false
                postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; removeCallbacks(longPress); lastY = event.y; return true }
            MotionEvent.ACTION_MOVE -> {
                if (multi || event.pointerCount > 1) {
                    multi = true; removeCallbacks(longPress)
                    val dy = event.y - lastY
                    if (abs(dy) > density) sendScroll(-dy / (24 * density))
                } else {
                    if (hypot(event.x - startX, event.y - startY) > 8 * density) { moved = true; removeCallbacks(longPress) }
                    if (moved) {
                        cursor = cursor?.move((event.x - lastX) * 1.5f, (event.y - lastY) * 1.5f, width.toFloat(), height.toFloat())
                        if (held) sendTouch(MotionEvent.ACTION_MOVE)
                        invalidate()
                    }
                }
                lastX = event.x; lastY = event.y; return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (!moved && !multi && !rightClicked && pad.contains(event.x, event.y) && !held) { sendClick(false); performClick() }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); releaseDrag(cancel = true); return true }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onDetachedFromWindow() { removeCallbacks(longPress); releaseDrag(cancel = true); super.onDetachedFromWindow() }
    private fun toggleDrag() {
        if (held) releaseDrag(false) else { downTime = SystemClock.uptimeMillis(); held = true; sendTouch(MotionEvent.ACTION_DOWN); invalidate() }
    }
    private fun releaseDrag(cancel: Boolean) { if (held) { sendTouch(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP); held = false; invalidate() } }
    private fun targetPosition(): Pair<Float, Float> {
        val own = IntArray(2); val target = IntArray(2); getLocationOnScreen(own); desktop.getLocationOnScreen(target)
        val p = cursor ?: VirtualCursor(0f, 0f)
        return Pair(p.x + own[0] - target[0], p.y + own[1] - target[1])
    }
    private fun sendTouch(action: Int) {
        val (x, y) = targetPosition(); val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(downTime, now, action, x, y, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        desktop.dispatchTouchEvent(e); e.recycle()
    }
    private fun sendClick(secondary: Boolean) {
        if (!secondary) { downTime = SystemClock.uptimeMillis(); sendTouch(MotionEvent.ACTION_DOWN); sendTouch(MotionEvent.ACTION_UP); return }
        val (x, y) = targetPosition(); val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, MotionEvent.BUTTON_SECONDARY, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
            desktop.dispatchTouchEvent(e); e.recycle()
        }
    }
    private fun sendScroll(amount: Float) {
        if (held) return
        val (x, y) = targetPosition(); val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; setAxisValue(MotionEvent.AXIS_VSCROLL, amount) }
        val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        desktop.dispatchGenericMotionEvent(e); e.recycle()
    }
}
