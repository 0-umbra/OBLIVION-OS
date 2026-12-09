package com.oblivion.os

import com.oblivion.os.data.defaults
import com.oblivion.os.data.validPins
import org.junit.Assert.*
import org.junit.Test

class PreferencesTest {
    @Test fun defaultsComeFromRegistryAndUnknownPinsAreDiscarded() {
        assertEquals(setOf("settings", "files", "documents"), defaults())
        assertEquals(setOf("calculator"), validPins(setOf("calculator", "removed")))
        assertTrue(validPins(emptySet()).isEmpty())
    }
}
