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

/** A sibling of the desktop view keeps physical gestures separate from dispatched pointer events. */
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
    private var pressStarted = 0L
    private var sensitivity = 1.5f
    private var cursorScale = 1f
    private var cursorStyle = 0
    private var panelVisible = true
    private var panelLeft = false
    private var panelPointer = -1
    private var panelButton = -1
    private var panelGesture = false
    private var movementPointer = -1
    private val panelRect = RectF()
    private fun buttonRect(index: Int): RectF {
        val side = 46 * density
        val left = if (panelLeft) 8 * density else width - 8 * density - side
        val top = (height - 55 * density - side * 4).coerceAtLeast(0f) + side * index
        panelRect.set(left, top, left + side, top + side)
        return panelRect
    }
    private fun panelHit(x: Float, y: Float): Int {
        if (!panelVisible) return -1
        return (0..3).firstOrNull { buttonRect(it).contains(x, y) } ?: -1
    }
    private fun pressPanel(index: Int, pointer: Int) {
        panelGesture = true; panelPointer = pointer; panelButton = index
        when (index) {
            0 -> if (!held) { downTime = SystemClock.uptimeMillis(); held = true; sendTouch(MotionEvent.ACTION_DOWN) }
            1 -> sendClick(true)
            2 -> sendScroll(1f)
            3 -> sendScroll(-1f)
        }
        invalidate()
    }
    private fun finishPanel(cancel: Boolean) {
        if (panelButton == 0) releaseDrag(cancel)
        panelPointer = -1; panelButton = -1; invalidate()
    }
    private val ownLocation = IntArray(2)
    private val targetLocation = IntArray(2)
    private val path = Path()
    private val density = resources.displayMetrics.density
    private fun centroidY(event: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until event.pointerCount) sum += event.getY(i)
        return sum / event.pointerCount
    }
    fun configure(size: Float, speed: Float, style: Int, showPanel: Boolean = true, left: Boolean = false) {
        if (!showPanel && panelPointer != -1) finishPanel(true)
        panelVisible = showPanel; panelLeft = left
        cursorScale = size.coerceIn(.7f, 1.8f)
        sensitivity = speed.coerceIn(.5f, 3f)
        cursorStyle = style.coerceIn(0, 2)
        invalidate()
    }
    init { isFocusable = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; contentDescription = "Virtual mouse. Swipe to move, tap to click, hold to right click, hold and move to drag, or use two fingers to scroll." }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cursor = (cursor ?: VirtualCursor(w * .5f, h * .5f)).move(0f, 0f, w.toFloat(), h.toFloat())
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (panelVisible) {
            val labels = arrayOf("L", "R", "↑", "↓")
            for (i in labels.indices) {
                val rect = buttonRect(i)
                paint.color = if (panelButton == i) Color.rgb(121, 112, 184) else Color.argb(225, 40, 45, 65)
                canvas.drawRoundRect(rect, 6 * density, 6 * density, paint)
                paint.color = Color.WHITE; paint.textSize = 19 * density; paint.textAlign = Paint.Align.CENTER
                canvas.drawText(labels[i], rect.centerX(), rect.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
            }
            paint.textAlign = Paint.Align.LEFT
        }
        val point = cursor ?: return
        val d = density * cursorScale
        if (cursorStyle == 2) {
            paint.color = Color.BLACK; paint.strokeWidth = 4 * d
            canvas.drawLine(point.x - 9 * d, point.y, point.x + 9 * d, point.y, paint)
            canvas.drawLine(point.x, point.y - 9 * d, point.x, point.y + 9 * d, paint)
            paint.color = Color.WHITE; paint.strokeWidth = 2 * d
            canvas.drawLine(point.x - 9 * d, point.y, point.x + 9 * d, point.y, paint)
            canvas.drawLine(point.x, point.y - 9 * d, point.x, point.y + 9 * d, paint)
            return
        }
        path.reset(); path.moveTo(point.x, point.y); path.lineTo(point.x, point.y + 25 * d); path.lineTo(point.x + 7 * d, point.y + 19 * d); path.lineTo(point.x + 13 * d, point.y + 31 * d); path.lineTo(point.x + 17 * d, point.y + 29 * d); path.lineTo(point.x + 11 * d, point.y + 17 * d); path.lineTo(point.x + 21 * d, point.y + 17 * d); path.close()
        paint.color = if (cursorStyle == 1) Color.WHITE else Color.BLACK; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL; paint.color = if (cursorStyle == 1) Color.BLACK else Color.WHITE; canvas.drawPath(path, paint)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // A physical mouse remains a normal desktop input, not a virtual gesture.
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panelGesture = false; movementPointer = -1
                val hit = panelHit(event.x, event.y)
                if (hit >= 0) { pressPanel(hit, event.getPointerId(0)); return true }
                startX = event.x; startY = event.y; lastX = event.x; lastY = event.y
                moved = false; multi = false; pressStarted = event.eventTime
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (panelGesture) {
                    if (panelButton == 0 && movementPointer == -1) {
                        movementPointer = event.getPointerId(event.actionIndex)
                        lastX = event.getX(event.actionIndex); lastY = event.getY(event.actionIndex)
                    }
                    return true
                }
                multi = true
                releaseDrag(cancel = true)
                lastY = centroidY(event)
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (panelGesture) {
                    val released = event.getPointerId(event.actionIndex)
                    if (released == panelPointer) finishPanel(false)
                    if (released == movementPointer) movementPointer = -1
                    return true
                }
                val remaining = if (event.actionIndex == 0) 1 else 0
                if (remaining < event.pointerCount) lastY = event.getY(remaining)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (panelGesture) {
                    val index = event.findPointerIndex(movementPointer)
                    if (held && index >= 0) {
                        val x = event.getX(index); val y = event.getY(index)
                        cursor = cursor?.move((x - lastX) * sensitivity, (y - lastY) * sensitivity, width.toFloat(), height.toFloat())
                        lastX = x; lastY = y; sendTouch(MotionEvent.ACTION_MOVE); invalidate()
                    }
                    return true
                }
                if (multi || event.pointerCount > 1) {
                    multi = true
                    val y = centroidY(event)
                    val dy = y - lastY
                    if (abs(dy) > density) sendScroll(-dy / (24 * density))
                    lastY = y
                } else {
                    if (!moved && hypot(event.x - startX, event.y - startY) > 8 * density) {
                        moved = true
                        if (event.eventTime - pressStarted >= android.view.ViewConfiguration.getLongPressTimeout()) {
                            downTime = SystemClock.uptimeMillis(); held = true; sendTouch(MotionEvent.ACTION_DOWN)
                        }
                    }
                    if (moved) {
                        cursor = cursor?.move((event.x - lastX) * sensitivity, (event.y - lastY) * sensitivity, width.toFloat(), height.toFloat())
                        if (held) sendTouch(MotionEvent.ACTION_MOVE)
                        invalidate()
                    }
                    lastX = event.x; lastY = event.y
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (panelGesture) { finishPanel(false); panelGesture = false; movementPointer = -1; return true }
                if (held) releaseDrag(cancel = false)
                else if (!moved && !multi) {
                    sendClick(event.eventTime - pressStarted >= android.view.ViewConfiguration.getLongPressTimeout())
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { if (panelGesture) finishPanel(true) else releaseDrag(cancel = true); panelGesture = false; movementPointer = -1; return true }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onDetachedFromWindow() { releaseDrag(cancel = true); super.onDetachedFromWindow() }
    private fun releaseDrag(cancel: Boolean) { if (held) { sendTouch(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP); held = false; invalidate() } }
    private fun targetPosition(): Pair<Float, Float> {
        getLocationOnScreen(ownLocation); desktop.getLocationOnScreen(targetLocation)
        val p = cursor ?: VirtualCursor(0f, 0f)
        return Pair(p.x + ownLocation[0] - targetLocation[0], p.y + ownLocation[1] - targetLocation[1])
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
