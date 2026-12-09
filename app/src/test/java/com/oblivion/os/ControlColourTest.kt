package com.oblivion.os

import com.oblivion.os.controlstudio.ControlColors
import com.oblivion.os.controlstudio.ControlLayout
import com.oblivion.os.controlstudio.ControlProfiles
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ControlColourTest {

    @Test fun validHexColoursParseAndNormalize() {
        assertEquals(0xFF282D41.toInt(), ControlColors.parse("#282D41"))
        assertEquals(0xFF282D41.toInt(), ControlColors.parse("#282d41"))
        assertEquals(0xFFAABBCC.toInt(), ControlColors.parse("#ABC"))
        assertEquals(0x80FF00AA.toInt(), ControlColors.parse("#80FF00AA"))
        assertEquals(0xFFFFFFFF.toInt(), ControlColors.parse("  #ffffff  "))
        assertEquals("#282D41", ControlColors.normalize("#282d41"))
        assertEquals("#AABBCC", ControlColors.normalize("#AbC"))
        assertEquals("#80FF00AA", ControlColors.normalize("#80ff00aa"))
        assertEquals("#282D41", ControlColors.normalize("#FF282D41"))
    }

    @Test fun invalidColourInputIsRejected() {
        val invalid = listOf(
            "", "   ", "#", "#1", "#12", "#12345", "#1234567", "#123456789", "#GGGGGG",
            "#282D4G", "282D41", "red", "#282D41FF0", "##282D41",
        )
        invalid.forEach { input ->
            assertNull("'$input' must not parse", ControlColors.parse(input))
            assertNull("'$input' must not normalize", ControlColors.normalize(input))
            assertFalse("'$input' must not be valid", ControlColors.isValid(input))
        }
    }

    @Test fun hsvConversionRoundTripsWithinOneStep() {
        listOf("#282D41", "#A99AE8", "#FF5252", "#00FF00", "#0000FF", "#808080", "#FFFFFF", "#000000").forEach { hex ->
            val argb = ControlColors.parse(hex)!!
            val hsv = ControlColors.rgbToHsv(argb)
            val back = ControlColors.hsvToRgb(hsv[0], hsv[1], hsv[2])
            for (shift in intArrayOf(24, 16, 8, 0)) {
                val expected = (argb shr shift) and 0xFF
                val actual = (back shr shift) and 0xFF
                assertTrue("channel@$shift of $hex: $expected vs $actual", kotlin.math.abs(expected - actual) <= 1)
            }
        }
    }

    @Test fun toHexRoundTripsThroughParse() {
        assertEquals("#282D41", ControlColors.toHex(ControlColors.parse("#282D41")!!))
        assertEquals("#80FF00AA", ControlColors.toHex(ControlColors.parse("#80ff00aa")!!))
    }

    @Test fun validColoursInSavedProfilesAreCanonicalizedWithoutChangingColour() {
        val raw = """{"items":[{"id":0,"fill":"#abc","border":"#282d41","text":"#FF00FF"}]}"""
        val item = ControlLayout.parse(raw).items.single()
        assertEquals("#AABBCC", item.fill)
        assertEquals("#282D41", item.border)
        assertEquals("#FF00FF", item.text)
    }

    @Test fun nonHexLegacyColourStringsArePreservedNotRewritten() {
        // Older profiles could hold any string; renderers already fell back to the
        // default colours for unparseable ones, so preserving them keeps behaviour.
        val raw = """{"items":[{"id":0,"fill":"red","border":"oops-a-daisy","text":""}]}"""
        val item = ControlLayout.parse(raw).items.single()
        assertEquals("red", item.fill)
        assertEquals("oops-a-dai", item.border)
        assertEquals("", item.text)
    }

    @Test fun profilesSavedBeforeTheColourPickerStillRoundTrip() {
        val legacy = ControlLayout.default().toJsonString()
        val exported = ControlProfiles.export(mapOf("Old" to legacy))
        val imported = ControlProfiles.parseImport(exported)
        assertEquals(setOf("Old"), imported!!.keys)
        assertEquals(ControlLayout.default().items, ControlLayout.parse(imported["Old"]).items)
    }

    @Test fun pickerValuesUseTheStorageFormatSavedProfilesExpect() {
        val hsv = ControlColors.rgbToHsv(ControlColors.parse("#3A7BD5")!!)
        val picked = ControlColors.toHex(ControlColors.hsvToRgb(hsv[0], hsv[1], hsv[2]))
        assertEquals(picked, ControlColors.normalize(picked))
        val layout = ControlLayout.default().withItem(0) { it.copy(fill = picked) }
        assertEquals(picked, ControlLayout.parse(layout.toJsonString()).items[0].fill)
    }
}
