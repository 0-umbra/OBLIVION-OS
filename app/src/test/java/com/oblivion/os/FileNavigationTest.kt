package com.oblivion.os

import com.oblivion.os.apps.FileNavigation
import org.junit.Assert.*
import org.junit.Test

class FileNavigationTest {
    @Test fun navigationCannotEscapeChosenRoot() {
        val empty = FileNavigation()
        assertEquals(empty, empty.enter("child"))
        val root = empty.select("tree/root")
        assertEquals(root, root.back())
        val child = root.enter("tree/child").enter("tree/grandchild")
        assertEquals(root, child.back().back().back())
        assertEquals(listOf("other"), child.select("other").path)
        assertEquals(root, root.enter(""))
    }
}
