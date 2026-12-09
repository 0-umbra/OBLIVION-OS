package com.oblivion.os

import com.oblivion.os.web.WEB_HOME
import com.oblivion.os.web.WebTab
import com.oblivion.os.web.encodeSessionTabs
import com.oblivion.os.web.parseSessionTabs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebSessionTest {

    @Test fun roundTripPreservesTabMetadata() {
        val tabs = listOf(WebTab(0, "https://example.com/", "Example"), WebTab(3, "https://duckduckgo.com/", "Search"))
        val parsed = parseSessionTabs(encodeSessionTabs(tabs))
        assertEquals(tabs, parsed)
    }

    @Test fun unsupportedSchemesAndOversizedUrlsAreDropped() {
        val raw = """[
            {"id":0,"url":"https://ok.example/","title":"OK"},
            {"id":1,"url":"javascript:alert(1)","title":"Bad"},
            {"id":2,"url":"file:///data/private","title":"Bad"},
            {"id":3,"url":"https://ok.example/${"a".repeat(2100)}","title":"Huge"},
            {"id":4,"url":"${"https://ok.example/x".repeat(500)}","title":"Huge"}
        ]"""
        val parsed = parseSessionTabs(raw)
        assertEquals(listOf(0), parsed.map { it.id })
        assertEquals("https://ok.example/", parsed.single().url)
    }

    @Test fun malformedSessionJsonYieldsNoTabsInsteadOfCrashing() {
        assertTrue(parseSessionTabs(null).isEmpty())
        assertTrue(parseSessionTabs("").isEmpty())
        assertTrue(parseSessionTabs("{broken").isEmpty())
    }

    @Test fun sessionIsCappedAtEightTabs() {
        val tabs = (0 until 12).map { WebTab(it, "https://site$it.example/", "T$it") }
        val parsed = parseSessionTabs(encodeSessionTabs(tabs))
        assertEquals(8, parsed.size)
        assertEquals((0 until 8).toList(), parsed.map { it.id })
    }

    @Test fun titlesAreBoundedAndHomeIsValid() {
        val parsed = parseSessionTabs(encodeSessionTabs(listOf(WebTab(0, WEB_HOME, "T".repeat(500)))))
        assertEquals(100, parsed.single().title.length)
        assertEquals(WEB_HOME, parsed.single().url)
    }
}
