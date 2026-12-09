package com.oblivion.os

import com.oblivion.os.controlstudio.CONTROL_ACTIONS
import com.oblivion.os.controlstudio.ControlPresets
import com.oblivion.os.controlstudio.MAX_CONTROLS
import com.oblivion.os.controlstudio.MAX_PROFILE_NAME
import com.oblivion.os.controlstudio.isBrowserAction
import com.oblivion.os.web.BrowserCommand
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PresetBehaviorTest {

    @Test fun gamingPresetControlsPerformOnlyMeaningfulInAppActions() {
        val gaming = ControlPresets.builtin("Gaming")
        val expected = listOf(
            "CLICK" to "click",
            "DRAG" to "left",
            "RMB" to "right",
            "WHEEL+" to "scroll_up",
            "WHEEL-" to "scroll_down",
            "SPACE" to "key",
            "ESC" to "key",
        )
        assertEquals(expected.map { it.first }, gaming.items.map { it.label })
        assertEquals(expected.map { it.second }, gaming.items.map { it.action })
        // Every key control carries a real key code so pressing it does something.
        gaming.items.filter { it.action == "key" }.forEach {
            assertTrue("key control ${it.label} needs a key code", it.keyCode != 0)
        }
    }

    @Test fun gamingPresetDoesNotClaimExternalGameCompatibility() {
        val claims = listOf("JUMP", "SPRINT", "INVENTORY", "USE", "MOVE", "FIRE", "SHOOT", "ATTACK", "CROUCH", "PRONE", "WASD")
        val gaming = ControlPresets.builtin("Gaming")
        (gaming.items.map { it.label } + gaming.items.map { it.name }).forEach { text ->
            claims.forEach { claim ->
                assertFalse("'$text' must not claim external game action '$claim'", text.contains(claim, ignoreCase = true))
            }
        }
    }

    @Test fun browserPresetControlsAllPerformRealBrowserActions() {
        val browser = ControlPresets.builtin("Browser")
        assertTrue(browser.items.isNotEmpty())
        browser.items.forEach { item ->
            val command = BrowserCommand.fromAction(item.action)
            assertNotNull("browser preset control ${item.label} must map to a real browser action", command)
        }
        val commands = browser.items.mapNotNull { BrowserCommand.fromAction(it.action) }.toSet()
        assertTrue(BrowserCommand.BACK in commands)
        assertTrue(BrowserCommand.RELOAD in commands)
        assertTrue(BrowserCommand.NEXT_TAB in commands && BrowserCommand.PREV_TAB in commands)
        assertTrue(BrowserCommand.ZOOM_IN in commands && BrowserCommand.ZOOM_OUT in commands)
    }

    @Test fun presetsUseOnlySupportedActionsAndFitTheLayoutCaps() {
        ControlPresets.names.forEach { name ->
            val layout = ControlPresets.builtin(name)
            assertEquals(name, layout.preset)
            assertTrue(layout.items.isNotEmpty())
            assertTrue(layout.items.size <= MAX_CONTROLS)
            layout.items.forEach { item ->
                assertTrue("preset $name uses unsupported action ${item.action}", item.action in CONTROL_ACTIONS)
                assertTrue(item.label.length <= 10)
                assertTrue(item.name.length <= MAX_PROFILE_NAME)
            }
        }
    }

    @Test fun legacyActionStringsRemainValidForSavedProfiles() {
        listOf("key", "left", "right", "click", "scroll_up", "scroll_down").forEach { action ->
            assertTrue(action in CONTROL_ACTIONS)
            assertFalse(isBrowserAction(action))
        }
        BrowserCommand.entries.forEach { command ->
            assertTrue(command.action in CONTROL_ACTIONS)
            assertTrue(isBrowserAction(command.action))
        }
    }
}
