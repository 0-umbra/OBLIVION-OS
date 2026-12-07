package com.oblivion.os

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
        val buttons = mutableListOf<Int>()
        val scroll = mutableListOf<Float>()
        override fun onTouchEvent(event: MotionEvent): Boolean {
            events.add(Triple(event.actionMasked, event.x, event.y)); buttons.add(event.buttonState); return true
        }
        override fun onGenericMotionEvent(event: MotionEvent): Boolean { scroll.add(event.getAxisValue(MotionEvent.AXIS_VSCROLL)); return true }
    }
    private fun send(view: View, down: Long, time: Long, action: Int, x: Float, y: Float) {
        MotionEvent.obtain(down, time, action, x, y, 0).also { view.dispatchTouchEvent(it); it.recycle() }
    }
    @Test fun cursorClampsToWindowBounds() {
        assertEquals(VirtualCursor(0f, 99f), VirtualCursor(40f, 40f).move(-100f, 1000f, 200f, 100f))
    }
    @Test fun swipingAnywhereMovesWithoutClickAndTwoTapsClickAtCursor() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        send(view, 0, 0, MotionEvent.ACTION_DOWN, 20f, 20f)
        send(view, 0, 10, MotionEvent.ACTION_MOVE, 60f, 20f)
        send(view, 0, 20, MotionEvent.ACTION_UP, 60f, 20f)
        assertTrue(target.events.isEmpty())
        repeat(2) { n ->
            val t = 100L + n * 100
            send(view, t, t, MotionEvent.ACTION_DOWN, 900f, 500f)
            send(view, t, t + 20, MotionEvent.ACTION_UP, 900f, 500f)
        }
        assertEquals(listOf(0, 1, 0, 1), target.events.map { it.first })
        assertEquals(560f, target.events.first().second, .01f)
    }
    @Test fun longPressRightClicksAndLongPressMoveDrags() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        val timeout = ViewConfiguration.getLongPressTimeout().toLong()
        send(view, 0, 0, MotionEvent.ACTION_DOWN, 200f, 100f)
        send(view, 0, timeout + 1, MotionEvent.ACTION_UP, 200f, 100f)
        assertEquals(MotionEvent.BUTTON_SECONDARY, target.buttons.first())
        target.events.clear()
        send(view, 2000, 2000, MotionEvent.ACTION_DOWN, 200f, 100f)
        send(view, 2000, 2000 + timeout + 1, MotionEvent.ACTION_MOVE, 240f, 100f)
        send(view, 2000, 2000 + timeout + 20, MotionEvent.ACTION_UP, 240f, 100f)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), target.events.map { it.first })
    }
    @Test fun physicalMouseIsNotCaptured() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        event.source = InputDevice.SOURCE_MOUSE
        assertFalse(view.dispatchTouchEvent(event)); event.recycle()
    }
    @Test fun twoFingerGestureSendsScrollWithoutClick() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600) }
        send(view, 0, 0, MotionEvent.ACTION_DOWN, 20f, 100f)
        val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }, MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER })
        fun pointers(y: Float) = arrayOf(MotionEvent.PointerCoords().apply { x = 20f; this.y = y; pressure = 1f }, MotionEvent.PointerCoords().apply { x = 80f; this.y = y; pressure = 1f })
        fun multi(action: Int, time: Long, y: Float) { MotionEvent.obtain(0, time, action, 2, properties, pointers(y), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0).also { view.dispatchTouchEvent(it); it.recycle() } }
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 10, 100f)
        multi(MotionEvent.ACTION_MOVE, 20, 70f)
        send(view, 0, 30, MotionEvent.ACTION_UP, 20f, 70f)
        assertTrue(target.scroll.isNotEmpty())
        assertTrue(target.events.isEmpty())
    }
}
