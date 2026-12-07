package com.oblivion.os

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import android.view.View
import com.oblivion.os.input.VirtualCursor
import com.oblivion.os.input.VirtualMouseView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VirtualMouseTest {
    private class Target(context: Context) : View(context) {
        val events = mutableListOf<Triple<Int, Float, Float>>()
        override fun onTouchEvent(event: MotionEvent): Boolean {
            events.add(Triple(event.actionMasked, event.x, event.y))
            return true
        }
    }
    @Test fun cursorClampsToWindowBounds() {
        assertEquals(VirtualCursor(0f, 99f), VirtualCursor(40f, 40f).move(-100f, 1000f, 200f, 100f))
    }
    @Test fun padTapSendsClickAtCursorAndSwipeOnlyMovesCursor() {
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val pad = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        val x = 1000 - 100 * density; val y = 600 - 110 * density
        val now = SystemClock.uptimeMillis()
        fun event(action: Int, dx: Float = 0f) = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x + dx, y, 0)
        event(MotionEvent.ACTION_DOWN).also { pad.dispatchTouchEvent(it); it.recycle() }
        event(MotionEvent.ACTION_MOVE, 20 * density).also { pad.dispatchTouchEvent(it); it.recycle() }
        event(MotionEvent.ACTION_UP, 20 * density).also { pad.dispatchTouchEvent(it); it.recycle() }
        assertTrue(target.events.isEmpty())
        event(MotionEvent.ACTION_DOWN).also { pad.dispatchTouchEvent(it); it.recycle() }
        event(MotionEvent.ACTION_UP).also { pad.dispatchTouchEvent(it); it.recycle() }
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), target.events.map { it.first })
        assertEquals(500f + 30 * density, target.events.first().second, .01f)
        assertEquals(300f, target.events.first().third, .01f)
    }
    @Test fun dragButtonKeepsPointerDownDuringPadSwipe() {
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val pad = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        val now = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) { MotionEvent.obtain(now, now, action, x, y, 0).also { pad.dispatchTouchEvent(it); it.recycle() } }
        val x = 1000 - 100 * density
        val buttonY = 600 - 30 * density
        val padY = 600 - 110 * density
        send(MotionEvent.ACTION_DOWN, x, buttonY); send(MotionEvent.ACTION_UP, x, buttonY)
        send(MotionEvent.ACTION_DOWN, x, padY); send(MotionEvent.ACTION_MOVE, x + 20 * density, padY); send(MotionEvent.ACTION_UP, x + 20 * density, padY)
        send(MotionEvent.ACTION_DOWN, x, buttonY); send(MotionEvent.ACTION_UP, x, buttonY)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), target.events.map { it.first })
    }
    @Test fun physicalMouseIsNotCapturedByTouchpad() {
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val pad = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 1000 - 100 * density, 600 - 110 * density, 0)
        event.source = InputDevice.SOURCE_MOUSE
        assertFalse(pad.dispatchTouchEvent(event))
        event.recycle()
        assertTrue(target.events.isEmpty())
    }
}
