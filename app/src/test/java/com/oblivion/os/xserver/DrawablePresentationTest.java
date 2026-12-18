package com.oblivion.os.xserver;

import static org.junit.Assert.*;
import org.junit.Test;

public class DrawablePresentationTest {
    @Test public void resizedTaskbarDoesNotInheritRetirement() {
        DrawablePresentation old = new DrawablePresentation();
        old.retired = true;
        DrawablePresentation resized = old.replacement();
        assertTrue(old.retired);
        assertFalse(resized.retired);
        assertFalse(resized.redirected);
    }

    @Test public void redirectedSurfaceKeepsItsCompositingModeDuringResize() {
        DrawablePresentation old = new DrawablePresentation();
        old.redirected = true;
        old.retired = true;
        DrawablePresentation resized = old.replacement();
        assertTrue(resized.redirected);
        assertFalse(resized.retired);
    }
}
