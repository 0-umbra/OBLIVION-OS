package com.oblivion.os

import com.oblivion.os.controlstudio.ControlProfiles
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
    @Test fun handlePositionIsClampedPersistedAndReset() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repo = DesktopPreferencesRepository(context)
        repo.setPanelPosition(.2f, .3f)
        repo.setHandlePosition(2f, -.5f)
        repo.setScale("handleSize", 1.4f)
        val saved = DesktopPreferencesRepository(context).preferences.first()
        assertEquals(1f, saved.handleX, .001f)
        assertEquals(0f, saved.handleY, .001f)
        assertEquals(.2f, saved.panelX, .001f)
        assertEquals(1.4f, saved.handleSize, .001f)
        repo.setHandlePosition(Float.NaN, .4f)
        assertEquals(1f, repo.preferences.first().handleX, .001f)
        repo.resetHandlePosition()
        val reset = repo.preferences.first()
        assertEquals(-1f, reset.handleX, .001f)
        assertEquals(-1f, reset.handleY, .001f)
        assertEquals(.2f, reset.panelX, .001f)
    }
    @Test fun pinsAndSettingsAreRestoredByNewRepository() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val first = DesktopPreferencesRepository(context)
        assertEquals(setOf("settings", "files", "documents"), first.preferences.first().pins)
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
        assertEquals(setOf("notes", "settings", "documents"), reopened.pins)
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
        first.setPinned("documents", false)
        assertTrue(DesktopPreferencesRepository(context).preferences.first().pins.isEmpty())
    }
    @Test fun controlProfilesSupportSaveRenameDeleteAndImport() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repo = DesktopPreferencesRepository(context)
        repo.deleteControlPreset("Home")
        repo.deleteControlPreset("Desk")
        repo.deleteControlPreset("Work")
        repo.deleteControlPreset("Fresh")
        val layout = """{"preset":"X","items":[]}"""
        repo.setControlPreset("Home", layout)
        assertEquals(layout, ControlProfiles.decodeAll(repo.preferences.first().controlPresets)["Home"])
        repo.setControlPreset("Work", layout)
        assertFalse(repo.renameControlPreset("Home", "Work"))
        assertTrue(repo.renameControlPreset("Home", "Desk"))
        assertEquals(layout, ControlProfiles.decodeAll(repo.preferences.first().controlPresets)["Desk"])
        assertTrue(repo.deleteControlPreset("Desk"))
        assertFalse(repo.deleteControlPreset("Desk"))
        repo.setControlPreset("Desk", layout)
        val storedBefore = ControlProfiles.decodeAll(repo.preferences.first().controlPresets).size
        val added = repo.importControlPresets(mapOf("Work" to layout, "Fresh" to layout))
        assertEquals(2, added)
        val all = ControlProfiles.decodeAll(repo.preferences.first().controlPresets)
        assertEquals(storedBefore + 2, all.size)
        assertTrue("Work (2)" in all)
        assertTrue("Fresh" in all)
        assertEquals(layout, all["Work (2)"])
    }
    @Test fun importedProfilesRespectCountAndSizeCaps() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repo = DesktopPreferencesRepository(context)
        val storedBefore = ControlProfiles.decodeAll(repo.preferences.first().controlPresets).size
        val layout = """{"preset":"X","items":[]}"""
        val many = (1..80).associate { "Bulk$it" to layout }
        val oversized = mapOf("TooBig" to "z".repeat(20000))
        val added = repo.importControlPresets(many + oversized)
        assertEquals((64 - storedBefore).coerceAtLeast(0), added)
        val all = ControlProfiles.decodeAll(repo.preferences.first().controlPresets)
        assertTrue(all.size <= 64)
        assertFalse("TooBig" in all)
    }
}
