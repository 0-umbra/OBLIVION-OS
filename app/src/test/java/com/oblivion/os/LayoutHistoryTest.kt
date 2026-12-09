package com.oblivion.os

import com.oblivion.os.controlstudio.LayoutHistory
import org.junit.Assert.*
import org.junit.Test

class LayoutHistoryTest {

    @Test fun commitUndoRedoRoundTrip() {
        val history = LayoutHistory()
        history.seed("a")
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertNull(history.undo())
        assertNull(history.redo())
        history.commit("b")
        history.commit("c")
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals("c", history.present)
        assertEquals("b", history.undo())
        assertEquals("a", history.undo())
        assertNull(history.undo())
        assertEquals("b", history.redo())
        assertEquals("c", history.redo())
        assertNull(history.redo())
    }

    @Test fun commitDeduplicatesAndClearsRedo() {
        val history = LayoutHistory()
        history.seed("a")
        history.commit("b")
        history.commit("b")
        // The duplicate commit must not add a step: one undo reaches the seed and a
        // second undo has nothing left to return.
        assertEquals("a", history.undo())
        assertNull(history.undo())
        assertEquals("b", history.redo())
        history.commit("c")
        assertNull(history.redo())
        assertEquals("c", history.present)
        assertEquals("b", history.undo())
        assertEquals("a", history.undo())
    }

    @Test fun gesturesCollapseIntoASingleUndoStep() {
        val history = LayoutHistory()
        history.seed("0")
        history.beginGesture()
        history.update("1")
        history.update("2")
        history.update("3")
        history.endGesture()
        assertEquals("3", history.present)
        assertEquals("0", history.undo())
        assertEquals("3", history.redo())
        // An update outside an open gesture behaves like a discrete commit.
        history.update("4")
        assertEquals("4", history.present)
        assertEquals("3", history.undo())
    }

    @Test fun updateWithoutGestureBehavesLikeACommit() {
        val history = LayoutHistory()
        history.seed("0")
        history.update("1")
        history.update("2")
        assertEquals("1", history.undo())
        assertEquals("0", history.undo())
    }

    @Test fun historyIsBoundedToTheConfiguredLimit() {
        val history = LayoutHistory(limit = 3)
        history.seed("seed")
        repeat(10) { history.commit("state$it") }
        var steps = 0
        while (history.undo() != null) steps++
        assertEquals(3, steps)
    }

    @Test fun gestureWithoutChangesAddsNoUndoStep() {
        val history = LayoutHistory()
        history.seed("0")
        // A drag that starts and ends without moving anything must not create a step.
        history.beginGesture()
        history.endGesture()
        assertFalse(history.canUndo)
        assertNull(history.undo())
        // A gesture that does change state still collapses into a single step.
        history.beginGesture()
        history.update("1")
        history.update("2")
        history.endGesture()
        assertTrue(history.canUndo)
        assertEquals("2", history.present)
        assertEquals("0", history.undo())
    }

    @Test fun seedClearsBothStacks() {
        val history = LayoutHistory()
        history.seed("a")
        history.commit("b")
        history.seed("fresh")
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals("fresh", history.present)
    }
}
