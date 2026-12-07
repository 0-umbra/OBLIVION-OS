package com.oblivion.os

import android.content.pm.ActivityInfo
import com.oblivion.os.model.DesktopState
import com.oblivion.os.window.WindowState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import android.content.ComponentName

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DesktopInteractionTest {
    @Test fun manifestRequestsSensorLandscape() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, info.screenOrientation)
    }
    @Test fun windowsStackCycleAndTaskbarToggle() {
        var state = WindowState().open("calculator").open("notes")
        assertEquals(listOf("calculator", "notes"), state.windows.map { it.appId })
        state = state.cycle()
        assertEquals("calculator", state.activeId)
        assertEquals("calculator", state.windows.last().appId)
        state = state.taskbarClick("calculator")
        assertTrue(state.windows.last().minimized)
        state = state.taskbarClick("calculator")
        assertEquals("calculator", state.activeId)
        assertFalse(state.windows.last().minimized)
        val normal = state.toggleMaximize("calculator")
        assertFalse(normal.windows.last().maximized)
        assertTrue(normal.toggleMaximize("calculator").windows.last().maximized)
        assertEquals("notes", state.close("calculator").activeId)
    }
    @Test fun startMenuToggleAndDismiss() {
        val initial = DesktopState()
        assertTrue(initial.toggleStartMenu().isStartMenuOpen)
        assertFalse(initial.toggleStartMenu().closeStartMenu().isStartMenuOpen)
    }
}
