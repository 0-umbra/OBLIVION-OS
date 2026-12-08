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
    private var scrollSpeed = 1f
    private var scrollSensitivity = 1f
    private var scrollAcceleration = 1f
    private var smoothScroll = true
    private val wheel = WheelMotion()
    private var lastWheelTime = 0L
    private val wheelTick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastWheelTime).coerceIn(0L, 50L)) / 1000f
            lastWheelTime = now
            val delta = wheel.tick(dt)
            if (delta != 0f) sendScroll(delta)
            if (wheel.running) postOnAnimation(this)
        }
    }
    private fun startWheel(direction: Float) {
        removeCallbacks(wheelTick)
        sendScroll(wheel.start(direction, scrollSpeed, scrollSensitivity, scrollAcceleration, smoothScroll))
        lastWheelTime = SystemClock.uptimeMillis() + 180L
        postDelayed(wheelTick, 180L)
    }
    private fun stopWheel(cancel: Boolean) {
        if (cancel) wheel.cancel() else wheel.release()
        if (!wheel.running) removeCallbacks(wheelTick)
    }
    private var panelVisible = true
    private var panelLeft = false
    private var panelX = -1f
    private var panelY = -1f
    private var buttonScale = 1f
    private var buttonSpacing = 0f
    private var buttonOpacity = .85f
    private var handleOpacity = .85f
    private var handleX = -1f
    private var handleY = -1f
    private var handleScale = 1f
    private var cursorVisible = true
    var onHandleMove: (Float, Float) -> Unit = { _, _ -> }
    var onPanelMove: (Float, Float) -> Unit = { _, _ -> }
    var onPanelToggle: () -> Unit = {}
    private var handleGesture = false
    private var handleMoved = false
    private var handleStartX = 0f
    private var handleStartY = 0f
    private var anchorStartX = 0f
    private var anchorStartY = 0f
    private val handleRect = RectF()
    private var panelPointer = -1
    private var panelButton = -1
    private var panelGesture = false
    private var movementPointer = -1
    private val panelRect = RectF()
    private fun panelSide() = 46 * density * buttonScale
    private fun panelHeight() = panelSide() * 4 + buttonSpacing * density * 3
    private fun maxPanelX() = (width - panelSide()).coerceAtLeast(0f)
    private fun maxPanelY() = (height - panelHeight()).coerceAtLeast(0f)
    private fun anchorX(): Float = if (panelX >= 0f) panelX * maxPanelX() else (if (panelLeft) 8 * density else width - 8 * density - panelSide()).coerceIn(0f, maxPanelX())
    private fun anchorY(): Float = if (panelY >= 0f) panelY * maxPanelY() else (height - 55 * density - panelHeight()).coerceIn(0f, maxPanelY())
    private fun buttonRect(index: Int): RectF {
        val side = panelSide()
        val left = anchorX()
        val top = anchorY() + (side + buttonSpacing * density) * index
        panelRect.set(left, top, left + side, top + side)
        return panelRect
    }
    private fun handleRect(): RectF {
        val side = 36 * density * handleScale
        val preferred = if (anchorX() >= side + 4 * density) anchorX() - side - 4 * density else anchorX() + panelSide() + 4 * density
        val x = if (handleX >= 0f) handleX * (width - side).coerceAtLeast(0f) else preferred.coerceIn(0f, (width - side).coerceAtLeast(0f))
        val y = if (handleY >= 0f) handleY * (height - side).coerceAtLeast(0f) else anchorY().coerceIn(0f, (height - side).coerceAtLeast(0f))
        handleRect.set(x, y, x + side, y + side)
        return handleRect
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
            2 -> startWheel(1f)
            3 -> startWheel(-1f)
        }
        invalidate()
    }
    private fun finishPanel(cancel: Boolean) {
        if (panelButton == 0) releaseDrag(cancel)
        if (panelButton == 2 || panelButton == 3) stopWheel(cancel)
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
    fun configure(size: Float, speed: Float, style: Int, showPanel: Boolean = true, left: Boolean = false, wheelSpeed: Float = 1f, wheelSensitivity: Float = 1f, acceleration: Float = 1f, smooth: Boolean = true, x: Float = -1f, y: Float = -1f, buttonSize: Float = 1f, spacing: Float = 0f, opacity: Float = .85f, handleAlpha: Float = .85f, showCursor: Boolean = true, hx: Float = -1f, hy: Float = -1f, handleSize: Float = 1f) {
        if (!showPanel && panelPointer != -1) finishPanel(true)
        panelVisible = showPanel; panelLeft = left
        panelX = x; panelY = y; buttonScale = buttonSize.coerceIn(.75f, 1.15f); buttonSpacing = spacing.coerceIn(0f, 6f)
        buttonOpacity = opacity.coerceIn(.3f, 1f); handleOpacity = handleAlpha.coerceIn(.3f, 1f); cursorVisible = showCursor
        if (!handleGesture) { handleX = hx; handleY = hy }; handleScale = handleSize.coerceIn(.75f, 1.5f)
        scrollSpeed = wheelSpeed.coerceIn(.5f, 2f); scrollSensitivity = wheelSensitivity.coerceIn(.5f, 2f)
        scrollAcceleration = acceleration.coerceIn(.5f, 2f); smoothScroll = smooth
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
        val handle = handleRect()
        paint.color = Color.argb((handleOpacity * 255).toInt(), 40, 45, 65)
        canvas.drawRoundRect(handle, 6 * density, 6 * density, paint)
        paint.color = Color.WHITE; paint.strokeWidth = 2 * density
        for (i in 0..2) canvas.drawLine(handle.left + handle.width() * .25f, handle.top + handle.height() * (.3f + i * .18f), handle.right - handle.width() * .25f, handle.top + handle.height() * (.3f + i * .18f), paint)
        if (panelVisible) {
            val labels = arrayOf("L", "R", "↑", "↓")
            for (i in labels.indices) {
                val rect = buttonRect(i)
                paint.color = if (panelButton == i) Color.rgb(121, 112, 184) else Color.argb((buttonOpacity * 255).toInt(), 40, 45, 65)
                canvas.drawRoundRect(rect, 6 * density, 6 * density, paint)
                paint.color = Color.WHITE; paint.textSize = 19 * density; paint.textAlign = Paint.Align.CENTER
                canvas.drawText(labels[i], rect.centerX(), rect.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
            }
            paint.textAlign = Paint.Align.LEFT
        }
        if (!cursorVisible) return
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
                if (handleRect().contains(event.x, event.y)) {
                    handleGesture = true; handleMoved = false; handleStartX = event.x; handleStartY = event.y
                    anchorStartX = handleRect().left; anchorStartY = handleRect().top; return true
                }
                val hit = panelHit(event.x, event.y)
                if (hit >= 0) { pressPanel(hit, event.getPointerId(0)); return true }
                startX = event.x; startY = event.y; lastX = event.x; lastY = event.y
                moved = false; multi = false; pressStarted = event.eventTime
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (handleGesture) return true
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
                if (handleGesture) return true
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
                if (handleGesture) {
                    val dx = event.x - handleStartX; val dy = event.y - handleStartY
                    if (hypot(dx, dy) > 6 * density) handleMoved = true
                    if (handleMoved) {
                        val maxX = (width - 36 * density * handleScale).coerceAtLeast(0f)
                        val maxY = (height - 36 * density * handleScale).coerceAtLeast(0f)
                        handleX = if (maxX > 0f) (anchorStartX + dx).coerceIn(0f, maxX) / maxX else 0f
                        handleY = if (maxY > 0f) (anchorStartY + dy).coerceIn(0f, maxY) / maxY else 0f
                        invalidate()
                    }
                    return true
                }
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
                    if (abs(dy) > density) sendScroll(-dy / (android.view.ViewConfiguration.get(context).scaledVerticalScrollFactor.coerceAtLeast(1f)) * scrollSensitivity)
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
                if (handleGesture) {
                    handleGesture = false
                    if (handleMoved) onHandleMove(handleX, handleY) else onPanelToggle()
                    return true
                }
                if (panelGesture) { finishPanel(false); panelGesture = false; movementPointer = -1; return true }
                if (held) releaseDrag(cancel = false)
                else if (!moved && !multi) {
                    sendClick(event.eventTime - pressStarted >= android.view.ViewConfiguration.getLongPressTimeout())
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { handleGesture = false; if (panelGesture) finishPanel(true) else releaseDrag(cancel = true); panelGesture = false; movementPointer = -1; return true }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onDetachedFromWindow() { stopWheel(true); releaseDrag(cancel = true); super.onDetachedFromWindow() }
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
