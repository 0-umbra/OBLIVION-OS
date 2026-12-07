package com.oblivion.os

import com.oblivion.os.data.DesktopPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DesktopPreferencesRepositoryTest {
    @Test fun pinsAndSettingsAreRestoredByNewRepository() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val first = DesktopPreferencesRepository(context)
        assertEquals(setOf("settings", "files"), first.preferences.first().pins)
        first.setPinned("calculator", true)
        first.setPinned("notes", true)
        first.setPinned("files", false)
        first.setPinned("settings", false)
        first.setPinned("calculator", false)
        first.setPinned("settings", true)
        first.setPinned("settings", true)
        first.setPinned("unavailable", true)
        first.setDark(false)
        first.setVirtualMouse(false)
        first.setMousePanel(false)
        first.setPanelLeft(true)
        first.setScale("cursorSize", 1.6f)
        first.setScale("sensitivity", 9f)
        first.setScale("icon", 1.2f)
        first.setCursorStyle(2)
        first.setWallpaper("content://example/image")
        val reopened = DesktopPreferencesRepository(context).preferences.first()
        assertEquals(setOf("notes", "settings"), reopened.pins)
        assertFalse(reopened.dark)
        assertFalse(reopened.virtualMouse)
        assertFalse(reopened.mousePanel)
        assertTrue(reopened.panelLeft)
        assertEquals(1.6f, reopened.cursorSize, .001f)
        assertEquals(3f, reopened.cursorSensitivity, .001f)
        assertEquals(1.2f, reopened.iconScale, .001f)
        assertEquals(2, reopened.cursorStyle)
        first.resetAppearance()
        val reset = first.preferences.first()
        assertEquals(1f, reset.cursorSize, .001f)
        assertEquals(1.5f, reset.cursorSensitivity, .001f)
        assertEquals(1f, reset.iconScale, .001f)
        assertEquals(0, reset.cursorStyle)
        assertEquals("content://example/image", reopened.wallpaper)
        first.setPinned("notes", false)
        first.setPinned("settings", false)
        assertTrue(DesktopPreferencesRepository(context).preferences.first().pins.isEmpty())
    }
}
