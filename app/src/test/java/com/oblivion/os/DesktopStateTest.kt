package com.oblivion.os

import com.oblivion.os.model.DesktopState
import org.junit.Assert.*
import org.junit.Test

class DesktopStateTest {
    @Test fun menuStartsClosedAndTogglesBothWays() {
        val initial = DesktopState()
        assertFalse(initial.isStartMenuOpen)
        val open = initial.toggleStartMenu()
        assertTrue(open.isStartMenuOpen)
        assertFalse(open.toggleStartMenu().isStartMenuOpen)
        assertFalse(initial.isStartMenuOpen)
    }
    @Test fun closingIsIdempotent() {
        assertEquals(DesktopState(), DesktopState().closeStartMenu())
        assertEquals(DesktopState(), DesktopState(true).closeStartMenu().closeStartMenu())
    }
}
