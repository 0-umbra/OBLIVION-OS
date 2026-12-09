package com.oblivion.os

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.oblivion.os.controlstudio.ControlItem
import com.oblivion.os.controlstudio.ControlLayout
import com.oblivion.os.input.VirtualMouseView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Key-release handling, key combinations and browser-action routing for the overlay
 * panel. Each test drives VirtualMouseView with real touch sequences and asserts the
 * exact key events dispatched to the desktop view.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KeyDispatchTest {

    private class Target(context: Context) : View(context) {
        val keys = mutableListOf<KeyEvent>()
        override fun dispatchKeyEvent(event: KeyEvent): Boolean { keys.add(event); return true }
        override fun onTouchEvent(event: MotionEvent): Boolean = true
    }

    private fun control(id: Int, label: String, action: String, keyCode: Int, x: Float, y: Float) = ControlItem(
        id = id, name = label, label = label, action = action, keyCode = keyCode,
        x = x, y = y, width = 1f, height = 1f, size = 1f, opacity = 1f,
        fill = "#282D41", border = "#A99AE8", text = "#F0F0F2",
        borderWidth = 1.5f, radius = 8f, fontSize = 13f, visible = true,
    )

    private fun center(x: Float, y: Float, density: Float): Pair<Float, Float> {
        val side = 46f * density
        return Pair(x * (1000f - side) + side / 2f, y * (1000f - side) + side / 2f)
    }

    private fun send(view: View, down: Long, time: Long, action: Int, x: Float, y: Float) {
        MotionEvent.obtain(down, time, action, x, y, 0).also { view.dispatchTouchEvent(it); it.recycle() }
    }

    private fun sendMulti(view: View, time: Long, action: Int, points: List<Pair<Float, Float>>) {
        val properties = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply { x = points[i].first; y = points[i].second; pressure = 1f } }
        MotionEvent.obtain(0, time, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            .also { view.dispatchTouchEvent(it); it.recycle() }
    }

    private fun setup(vararg items: ControlItem): Pair<VirtualMouseView, Target> {
        val context = RuntimeEnvironment.getApplication()
        val target = Target(context).apply { layout(0, 0, 1000, 1000) }
        val json = ControlLayout("Keys", items.toList()).toJsonString()
        val view = VirtualMouseView(context, target).apply {
            layout(0, 0, 1000, 1000)
            configure(1f, 1.5f, 0, layoutJson = json)
        }
        return view to target
    }

    @Test fun keyControlsPressAndReleaseExactlyOnce() {
        val (view, target) = setup(control(0, "Space", "key", KeyEvent.KEYCODE_SPACE, .2f, .2f))
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val (cx, cy) = center(.2f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx, cy)
        send(view, 0, 20, MotionEvent.ACTION_UP, cx, cy)
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), target.keys.map { it.action })
        assertTrue(target.keys.all { it.keyCode == KeyEvent.KEYCODE_SPACE })
    }

    @Test fun heldModifierPlusSecondControlDispatchesAKeyCombination() {
        val (view, target) = setup(
            control(0, "Ctrl", "key", KeyEvent.KEYCODE_CTRL_LEFT, .1f, .2f),
            control(1, "E", "key", KeyEvent.KEYCODE_E, .3f, .2f),
        )
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val (cx0, cy0) = center(.1f, .2f, d)
        val (cx1, cy1) = center(.3f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx0, cy0)
        sendMulti(view, 10, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(cx0 to cy0, cx1 to cy1))
        sendMulti(view, 20, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(cx0 to cy0, cx1 to cy1))
        send(view, 0, 30, MotionEvent.ACTION_UP, cx0, cy0)
        assertEquals(
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP, KeyEvent.ACTION_UP),
            target.keys.map { it.action },
        )
        assertEquals(
            listOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_CTRL_LEFT),
            target.keys.map { it.keyCode },
        )
        // The E key events carry the Ctrl meta state: a real combination, not two bare keys.
        assertTrue(target.keys[1].metaState and KeyEvent.META_CTRL_ON != 0)
        assertTrue(target.keys[2].metaState and KeyEvent.META_CTRL_ON != 0)
    }

    @Test fun simultaneousHeldKeysAllReleaseExactlyOnce() {
        val (view, target) = setup(
            control(0, "Ctrl", "key", KeyEvent.KEYCODE_CTRL_LEFT, .1f, .2f),
            control(1, "Shift", "key", KeyEvent.KEYCODE_SHIFT_LEFT, .3f, .2f),
        )
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val (cx0, cy0) = center(.1f, .2f, d)
        val (cx1, cy1) = center(.3f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx0, cy0)
        sendMulti(view, 10, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(cx0 to cy0, cx1 to cy1))
        sendMulti(view, 20, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(cx0 to cy0, cx1 to cy1))
        send(view, 0, 30, MotionEvent.ACTION_UP, cx0, cy0)
        val downs = target.keys.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode }
        val ups = target.keys.filter { it.action == KeyEvent.ACTION_UP }.map { it.keyCode }
        assertEquals(2, downs.size)
        assertEquals(2, ups.size)
        assertEquals(downs.toSet(), ups.toSet())
    }

    @Test fun hidingThePanelMidPressStillReleasesTheKey() {
        val (view, target) = setup(control(0, "Space", "key", KeyEvent.KEYCODE_SPACE, .2f, .2f))
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val (cx, cy) = center(.2f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx, cy)
        view.configure(1f, 1.5f, 0, showPanel = false)
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), target.keys.map { it.action })
    }

    @Test fun layoutSwapMidPressStillReleasesTheOriginalKey() {
        val context = RuntimeEnvironment.getApplication()
        val d = context.resources.displayMetrics.density
        val target = Target(context).apply { layout(0, 0, 1000, 1000) }
        val spaceLayout = ControlLayout("Keys", listOf(control(0, "Space", "key", KeyEvent.KEYCODE_SPACE, .2f, .2f))).toJsonString()
        val eLayout = ControlLayout("Keys", listOf(control(0, "E", "key", KeyEvent.KEYCODE_E, .2f, .2f))).toJsonString()
        val view = VirtualMouseView(context, target).apply {
            layout(0, 0, 1000, 1000)
            configure(1f, 1.5f, 0, layoutJson = spaceLayout)
        }
        val (cx, cy) = center(.2f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx, cy)
        view.configure(1f, 1.5f, 0, layoutJson = eLayout)
        send(view, 0, 20, MotionEvent.ACTION_UP, cx, cy)
        // The press captured Space; the release must free Space, not the swapped-in E.
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), target.keys.map { it.action })
        assertTrue(target.keys.all { it.keyCode == KeyEvent.KEYCODE_SPACE })
    }

    @Test fun gestureCancelReleasesHeldKeys() {
        val (view, target) = setup(control(0, "Space", "key", KeyEvent.KEYCODE_SPACE, .2f, .2f))
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val (cx, cy) = center(.2f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx, cy)
        send(view, 0, 20, MotionEvent.ACTION_CANCEL, cx, cy)
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), target.keys.map { it.action })
    }

    @Test fun browserControlsRouteActionStringsAndSendNoKeys() {
        val (view, target) = setup(control(0, "Back", "browser_back", 0, .5f, .2f))
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val received = mutableListOf<String>()
        view.onBrowserAction = { received += it }
        val (cx, cy) = center(.5f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx, cy)
        send(view, 0, 20, MotionEvent.ACTION_UP, cx, cy)
        assertEquals(listOf("browser_back"), received)
        assertTrue(target.keys.isEmpty())
    }

    @Test fun nonBrowserControlsNeverFireBrowserActions() {
        val (view, target) = setup(control(0, "Space", "key", KeyEvent.KEYCODE_SPACE, .2f, .2f))
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val received = mutableListOf<String>()
        view.onBrowserAction = { received += it }
        val (cx, cy) = center(.2f, .2f, d)
        send(view, 0, 0, MotionEvent.ACTION_DOWN, cx, cy)
        send(view, 0, 20, MotionEvent.ACTION_UP, cx, cy)
        assertTrue(received.isEmpty())
        assertEquals(2, target.keys.size)
    }
}
