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
        assertEquals(setOf("calculator", "notes"), first.preferences.first().pins)
        first.setPinned("calculator", false)
        first.setPinned("settings", true)
        first.setPinned("settings", true)
        first.setPinned("unavailable", true)
        first.setDark(false)
        first.setVirtualMouse(false)
        first.setWallpaper("content://example/image")
        val reopened = DesktopPreferencesRepository(context).preferences.first()
        assertEquals(setOf("notes", "settings"), reopened.pins)
        assertFalse(reopened.dark)
        assertFalse(reopened.virtualMouse)
        assertEquals("content://example/image", reopened.wallpaper)
        first.setPinned("notes", false)
        first.setPinned("settings", false)
        assertTrue(DesktopPreferencesRepository(context).preferences.first().pins.isEmpty())
    }
}
