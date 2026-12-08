package com.oblivion.os

import com.oblivion.os.input.WheelMotion
import org.junit.Assert.*
import org.junit.Test

class WheelMotionTest {
    @Test fun tapHasOneDetentAndStops() {
        val wheel = WheelMotion()
        assertEquals(1f, wheel.start(1f, 1f, 1f, 1f, true), .001f)
        wheel.release(); assertFalse(wheel.running)
        assertEquals(-1f, wheel.start(-1f, 1f, 1f, 1f, true), .001f)
    }
    @Test fun holdAcceleratesAndReleaseDecelerates() {
        val wheel = WheelMotion(); wheel.start(-1f, 1f, 1f, 1f, true)
        val first = wheel.tick(.016f); val second = wheel.tick(.016f)
        assertTrue(first < 0); assertTrue(second < first)
        wheel.release(); val after = wheel.tick(.016f)
        assertTrue(after >= second)
        repeat(100) { wheel.tick(.016f) }; assertFalse(wheel.running)
    }
    @Test fun cancelAndNonSmoothStopImmediately() {
        val wheel = WheelMotion(); wheel.start(1f, 1f, 1f, 1f, false); wheel.tick(.016f); wheel.release()
        assertFalse(wheel.running)
        wheel.start(1f, 2f, 2f, 2f, true); wheel.cancel(); assertEquals(0f, wheel.tick(.016f), 0f)
    }
}
