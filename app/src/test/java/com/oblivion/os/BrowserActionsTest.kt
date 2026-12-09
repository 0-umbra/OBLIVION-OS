package com.oblivion.os

import com.oblivion.os.web.BrowserCommand
import com.oblivion.os.web.WebState
import com.oblivion.os.web.WebTab
import org.junit.Assert.*
import org.junit.Test

class BrowserActionsTest {

    @Test fun everyBrowserActionStringResolvesToExactlyOneCommand() {
        for (command in BrowserCommand.entries) {
            assertEquals(command, BrowserCommand.fromAction(command.action))
        }
    }

    @Test fun nonBrowserActionsResolveToNoCommand() {
        listOf("key", "left", "right", "click", "scroll_up", "scroll_down", "back", "browser_bogus", "").forEach { action ->
            assertNull("'$action' must not resolve to a browser command", BrowserCommand.fromAction(action))
        }
    }

    @Test fun tabNavigationWrapsAroundInBothDirections() {
        val state = WebState(listOf(WebTab(0), WebTab(1), WebTab(2)), activeId = 0, nextId = 3)
        assertEquals(1, state.nextTab().activeId)
        assertEquals(2, state.nextTab().nextTab().activeId)
        assertEquals(0, state.nextTab().nextTab().nextTab().activeId)
        assertEquals(2, state.prevTab().activeId)
        assertEquals(1, state.prevTab().prevTab().activeId)
        assertEquals(0, state.prevTab().prevTab().prevTab().activeId)
    }

    @Test fun singleTabNavigationStaysOnTheOnlyTab() {
        val single = WebState()
        assertEquals(single, single.nextTab())
        assertEquals(single, single.prevTab())
    }

    @Test fun tabNavigationMovesOnlyTheActiveTab() {
        val state = WebState(listOf(WebTab(5), WebTab(7), WebTab(9)), activeId = 7, nextId = 10)
        val next = state.nextTab()
        assertEquals(listOf(5, 7, 9), next.tabs.map { it.id })
        assertEquals(9, next.activeId)
        assertEquals(7, next.prevTab().activeId)
        assertEquals(5, next.prevTab().prevTab().activeId)
    }
}
