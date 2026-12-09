package com.oblivion.os

import com.oblivion.os.web.*
import org.junit.Assert.*
import org.junit.Test

class WebStateTest {
    @Test fun addressesRestrictSchemesAndEncodeSearch() {
        assertEquals("https://example.com", webAddress("example.com"))
        assertEquals("https://duckduckgo.com/?q=hello+world", webAddress("hello world"))
        assertNull(webAddress("javascript:alert(1)"))
        assertNull(webAddress("file:///data/private"))
        assertNull(webAddress("https://user:pass@example.com"))
    }
    @Test fun tabsHaveStableIdsAndLimit() {
        var state = WebState()
        repeat(12) { state = state.add() }
        assertEquals(8, state.tabs.size)
        assertEquals(7, state.activeId)
        assertEquals((0..7).toList(), state.tabs.map { it.id })
        assertEquals(6, state.close(7).activeId)
        assertEquals(state, state.select(999))
    }
}
