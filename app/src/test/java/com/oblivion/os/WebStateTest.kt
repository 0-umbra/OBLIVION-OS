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
        val state = WebState().add().add().add()
        assertEquals(3, state.tabs.size)
        assertEquals(2, state.activeId)
        assertEquals(1, state.close(2).activeId)
        assertEquals(state, state.select(999))
    }
}
