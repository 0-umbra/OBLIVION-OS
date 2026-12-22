package com.oblivion.os.inputcontrols;

import org.junit.Test;
import static org.junit.Assert.*;

public class LayoutHistoryTest {
    @Test public void undoRedoAndBranching() {
        LayoutHistory history = new LayoutHistory("[]");
        history.record("[A]");
        history.record("[A]");
        history.record("[A,B]");
        assertTrue(history.isDirty());
        assertEquals("[A]", history.undo());
        assertEquals("[]", history.undo());
        assertFalse(history.isDirty());
        assertEquals("[A]", history.redo());
        history.record("[C]");
        assertFalse(history.canRedo());
        assertEquals("[]", history.original());
    }

    @Test public void historyIsBoundedAndOriginalIsRetained() {
        LayoutHistory history = new LayoutHistory("base");
        for (int i = 0; i < 100; i++) history.record(Integer.toString(i));
        int count = 0;
        while (history.canUndo()) { history.undo(); count++; }
        assertEquals(24, count);
        assertEquals("base", history.original());
    }
}
