package com.oblivion.os

import com.oblivion.os.controlstudio.ControlLayout
import com.oblivion.os.controlstudio.ControlProfiles
import com.oblivion.os.controlstudio.MAX_LAYOUT_JSON
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ControlProfilesTest {

    private val layout = ControlLayout.default().toJsonString()

    @Test fun decodeAllKeepsOnlyValidLayoutEntries() {
        assertTrue(ControlProfiles.decodeAll(null).isEmpty())
        assertTrue(ControlProfiles.decodeAll("").isEmpty())
        assertTrue(ControlProfiles.decodeAll("not json").isEmpty())
        assertTrue(ControlProfiles.decodeAll("""{"x":42,"y":"nope"}""").isEmpty())
        val raw = JSONObject().put("Home", layout).toString()
        val decoded = ControlProfiles.decodeAll(raw)
        assertEquals(setOf("Home"), decoded.keys)
        assertEquals(layout, decoded["Home"])
    }

    @Test fun uniqueNameSuffixesWithoutCollidingAtMaxLength() {
        assertEquals("Layout", ControlProfiles.uniqueName(emptySet(), "Layout"))
        assertEquals("Layout (2)", ControlProfiles.uniqueName(listOf("Layout"), "Layout"))
        assertEquals("Layout (3)", ControlProfiles.uniqueName(listOf("Layout", "Layout (2)"), "Layout"))
        val long = "A".repeat(32)
        val result = ControlProfiles.uniqueName(listOf(long), long)
        assertTrue("suffix must keep the name within the 32-character cap", result.length <= 32)
        assertNotEquals(long, result)
        assertFalse(result in listOf(long))
    }

    @Test fun blankNamesFallBackToAProfileLabel() {
        assertEquals("Profile", ControlProfiles.uniqueName(emptySet(), "   "))
    }

    @Test fun exportEnvelopeRoundTripsThroughParseImport() {
        val exported = ControlProfiles.export(mapOf("Home" to layout, "Game" to layout))
        val imported = ControlProfiles.parseImport(exported)
        assertNotNull(imported)
        assertEquals(setOf("Home", "Game"), imported!!.keys)
        assertEquals(layout, imported["Home"])
    }

    @Test fun parseImportAcceptsPlainMapsAndBareLayouts() {
        val asMap = JSONObject().put("Mine", layout).toString()
        assertEquals(setOf("Mine"), ControlProfiles.parseImport(asMap)!!.keys)
        val bare = ControlProfiles.parseImport(layout)
        assertNotNull(bare)
        assertEquals(setOf("Imported layout"), bare!!.keys)
        assertEquals(layout, bare["Imported layout"])
    }

    @Test fun parseImportRejectsInvalidAndOversizedPayloads() {
        assertNull(ControlProfiles.parseImport(null))
        assertNull(ControlProfiles.parseImport(""))
        assertNull(ControlProfiles.parseImport("definitely not json"))
        assertNull(ControlProfiles.parseImport("""{"format":"something-else"}"""))
        val oversizedValue = JSONObject().put("Big", "y".repeat(MAX_LAYOUT_JSON + 1)).toString()
        assertNull(ControlProfiles.parseImport(oversizedValue))
    }

    @Test fun legacyKeyedLayoutsAreRecognizedAsLayouts() {
        val legacy = """{"0":{"label":"L","action":"left"},"1":{"label":"R","action":"right"}}"""
        val imported = ControlProfiles.parseImport(legacy)
        assertNotNull(imported)
        assertEquals(setOf("Imported layout"), imported!!.keys)
    }
}
