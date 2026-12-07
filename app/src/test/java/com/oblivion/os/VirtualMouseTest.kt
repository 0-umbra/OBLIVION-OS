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
    @Test fun handleTapOpensAndDragClampsWithoutMouseClick() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        var opens = 0
        var position: Pair<Float, Float>? = null
        val view = VirtualMouseView(context, target).apply {
            layout(0, 0, 1000, 600)
            configure(1f, 1.5f, 0, hx = 0f, hy = 0f)
            onPanelToggle = { opens++ }
            onHandleMove = { x, y -> position = x to y }
        }
        val d = context.resources.displayMetrics.density
        send(view, 0, 0, MotionEvent.ACTION_DOWN, 10 * d, 10 * d)
        send(view, 0, 10, MotionEvent.ACTION_UP, 10 * d, 10 * d)
        assertEquals(1, opens)
        send(view, 20, 20, MotionEvent.ACTION_DOWN, 10 * d, 10 * d)
        send(view, 20, 30, MotionEvent.ACTION_MOVE, 2000f, 2000f)
        send(view, 20, 40, MotionEvent.ACTION_UP, 2000f, 2000f)
        assertEquals(1f, position!!.first, .001f)
        assertEquals(1f, position!!.second, .001f)
        assertEquals(1, opens)
        assertTrue(target.events.isEmpty())
    }
    @Test fun cursorClampsToWindowBounds() {
        assertEquals(VirtualCursor(0f, 99f), VirtualCursor(40f, 40f).move(-100f, 1000f, 200f, 100f))
    }
    @Test fun swipingAnywhereMovesWithoutClickAndTwoTapsClickAtCursor() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600); configure(1f, 1.5f, 0, false) }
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
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600); configure(1f, 1.5f, 0, false) }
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
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600); configure(1f, 1.5f, 0, false) }
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        event.source = InputDevice.SOURCE_MOUSE
        assertFalse(view.dispatchTouchEvent(event)); event.recycle()
    }
    @Test fun twoFingerGestureSendsScrollWithoutClick() {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 600) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 600); configure(1f, 1.5f, 0, false) }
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
    @Test fun panelButtonsDispatchAtCursorAndHoldUntilRelease() {
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val target = Target(context).apply { layout(0, 0, 1000, 1000) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 1000) }
        val x = 1000f - 8 * density - 23 * density
        val top = (1000f - 55 * density - 184 * density).coerceAtLeast(0f)
        fun tapButton(index: Int, t: Long) {
            val y = top + (index * 46 + 23) * density
            send(view, t, t, MotionEvent.ACTION_DOWN, x, y)
            send(view, t, t + 20, MotionEvent.ACTION_UP, x, y)
        }
        tapButton(0, 0)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), target.events.map { it.first })
        assertEquals(500f, target.events.first().second, .01f)
        tapButton(1, 100)
        assertEquals(MotionEvent.BUTTON_SECONDARY, target.buttons[2])
        tapButton(2, 200); tapButton(3, 300)
        assertEquals(listOf(1f, -1f), target.scroll)
    }
    @Test fun holdingLeftPanelButtonAndMovingAnotherFingerDrags() {
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val target = Target(context).apply { layout(0, 0, 1000, 1000) }
        val view = VirtualMouseView(context, target).apply { layout(0, 0, 1000, 1000) }
        val x = 1000f - 31 * density
        val y = (1000f - 239 * density).coerceAtLeast(0f) + 23 * density
        send(view, 0, 0, MotionEvent.ACTION_DOWN, x, y)
        val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }, MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER })
        fun coords(secondX: Float) = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f }, MotionEvent.PointerCoords().apply { this.x = secondX; this.y = 200f; pressure = 1f })
        fun multi(action: Int, time: Long, secondX: Float) { MotionEvent.obtain(0, time, action, 2, properties, coords(secondX), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0).also { view.dispatchTouchEvent(it); it.recycle() } }
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 10, 200f)
        multi(MotionEvent.ACTION_MOVE, 20, 240f)
        multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 30, 240f)
        send(view, 0, 40, MotionEvent.ACTION_UP, x, y)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), target.events.map { it.first })
        assertEquals(560f, target.events[1].second, .01f)
    }
}
