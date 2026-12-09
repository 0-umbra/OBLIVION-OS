package com.oblivion.os

import com.oblivion.os.controlstudio.ControlItem
import com.oblivion.os.controlstudio.ControlLayout
import com.oblivion.os.controlstudio.ControlPresets
import com.oblivion.os.controlstudio.MAX_CONTROLS
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ControlStudioModelTest {

    private fun sampleItem(id: Int = 0) = ControlItem(
        id = id, name = "C$id", label = "B", action = "key", keyCode = 32,
        x = .5f, y = .5f, width = 1f, height = 1f, size = 1f, opacity = 1f,
        fill = "#282D41", border = "#A99AE8", text = "#F0F0F2",
        borderWidth = 1.5f, radius = 8f, fontSize = 13f, visible = true,
    )

    @Test fun blankAndGarbageLayoutsFallBackToTheClassicFourButtons() {
        listOf(null, "", "not json", "[]").forEach { raw ->
            val layout = ControlLayout.parse(raw)
            assertEquals(4, layout.items.size)
            assertEquals(listOf("left", "right", "scroll_up", "scroll_down"), layout.items.map { it.action })
            assertEquals(listOf("L", "R", "↑", "↓"), layout.items.map { it.label })
        }
    }

    @Test fun legacyKeyedLayoutMigratesWithIndexBasedActionsAndLabels() {
        val legacy = JSONObject()
            .put("0", JSONObject().put("size", 1.2).put("opacity", .5))
            .put("1", JSONObject().put("action", "scroll_up"))
            .toString()
        val layout = ControlLayout.parse(legacy)
        assertEquals(2, layout.items.size)
        assertEquals("left", layout.items[0].action)
        assertEquals("L", layout.items[0].label)
        assertEquals(1.2f, layout.items[0].size, .001f)
        assertEquals("scroll_up", layout.items[1].action)
        assertEquals("R", layout.items[1].label)
        assertEquals("Custom", layout.preset)
    }

    @Test fun itemsFormatParsesClampsAndValidates() {
        val raw = """{"preset":"Mine","items":[
            {"id":7,"name":"${"n".repeat(80)}","label":"${"l".repeat(30)}","action":"warp","keyCode":99999,
             "x":4,"y":-2,"width":9,"height":0.1,"opacity":7,"borderWidth":40,"radius":99,"fontSize":99,"visible":false}
        ]}"""
        val parsed = ControlLayout.parse(raw)
        assertEquals("Mine", parsed.preset)
        val item = parsed.items.single()
        assertEquals(7, item.id)
        assertEquals(32, item.name.length)
        assertEquals(10, item.label.length)
        assertEquals("key", item.action)
        assertTrue(item.keyCode <= 4096)
        assertEquals(1f, item.x, .001f)
        assertEquals(-1f, item.y, .001f)
        assertEquals(2.2f, item.width, .001f)
        assertEquals(.55f, item.height, .001f)
        assertEquals(1f, item.opacity, .001f)
        assertEquals(6f, item.borderWidth, .001f)
        assertEquals(24f, item.radius, .001f)
        assertEquals(24f, item.fontSize, .001f)
        assertFalse(item.visible)
    }

    @Test fun roundTripSerializationPreservesEveryField() {
        val original = ControlPresets.builtin("Gaming").copy(preset = "Saved")
        val parsed = ControlLayout.parse(original.toJsonString())
        assertEquals(original.preset, parsed.preset)
        assertEquals(original.items, parsed.items)
    }

    @Test fun autoPositionedControlsStayNegativeUntilEdited() {
        val defaults = ControlLayout.default()
        assertTrue(defaults.items.all { it.x < 0f && it.y < 0f })
        val moved = defaults.withItem(0) { it.copy(x = .25f, y = .75f) }
        assertEquals(.25f, moved.items[0].x, .001f)
        assertEquals(.75f, moved.items[0].y, .001f)
        assertTrue(moved.items.drop(1).all { it.x < 0f })
    }

    @Test fun controlCollectionOperationsRespectTheCapAndKeepIdsUnique() {
        var layout = ControlLayout("Test", emptyList())
        repeat(MAX_CONTROLS + 5) {
            layout = layout.addItem(sampleItem(layout.nextId()))
        }
        assertEquals(MAX_CONTROLS, layout.items.size)
        assertEquals(MAX_CONTROLS, layout.items.map { it.id }.toSet().size)
        val parsed = ControlLayout.parse(layout.toJsonString())
        assertEquals(MAX_CONTROLS, parsed.items.size)
        val removedId = layout.items.first().id
        val shrunk = layout.withoutItem(removedId)
        assertEquals(MAX_CONTROLS - 1, shrunk.items.size)
        assertFalse(removedId in shrunk.items.map { it.id })
        assertEquals(removedId, shrunk.nextId())
    }

    @Test fun clearingEveryControlRestoresDefaultsWithoutEmptyLayouts() {
        val emptied = ControlLayout("Test", emptyList())
        val parsed = ControlLayout.parse(emptied.toJsonString())
        assertEquals(4, parsed.items.size)
        assertEquals(ControlLayout.default().items.map { it.action }, parsed.items.map { it.action })
    }

    @Test fun duplicateIdsAreDedupedOnParse() {
        val raw = """{"items":[{"id":3,"label":"A"},{"id":3,"label":"B"},{"id":5,"label":"C"}]}"""
        val ids = ControlLayout.parse(raw).items.map { it.id }
        assertEquals(3, ids.size)
        assertEquals(3, ids.toSet().size)
    }
}
