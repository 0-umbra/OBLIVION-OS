package com.oblivion.os

import com.oblivion.os.window.WindowBounds
import com.oblivion.os.window.WindowState
import org.junit.Assert.*
import org.junit.Test

class WindowBoundsTest {
    @Test fun movementAndResizeAreClamped() {
        val moved = WindowBounds().move(9f, -9f)
        assertEquals(1f - moved.width, moved.x, .0001f)
        assertEquals(0f, moved.y, .0001f)
        val resized = moved.resize(-10f, 10f)
        assertEquals(.3f, resized.width, .0001f)
        assertEquals(1f, resized.height, .0001f)
    }
    @Test fun restoreRetainsGeometry() {
        val restored = WindowState().open("calculator").toggleMaximize("calculator").move("calculator", .1f, .1f)
        val bounds = restored.windows.single().bounds
        assertEquals(bounds, restored.toggleMaximize("calculator").toggleMaximize("calculator").windows.single().bounds)
    }
}
