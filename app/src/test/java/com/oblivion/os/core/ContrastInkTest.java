package com.oblivion.os.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class ContrastInkTest {
    @Test public void localBackingGuaranteesContrastOnBothExtremesAndColoredPixels() {
        // Test the renderer's actual implementation, including difficult midrange ink.
        for (int r = 0; r <= 255; r += 5) {
            for (int g = 0; g <= 255; g += 5) {
                for (int b = 0; b <= 255; b += 5) {
                    int foreground = 0xff000000 | (r << 16) | (g << 8) | b;
                    int backing = ContrastInk.backing(foreground);
                    for (int backdrop : new int[]{0xff000000, 0xffffffff, 0xffff6600, 0xff128cdf}) {
                        double ratio = ContrastInk.contrast(foreground, ContrastInk.composite(backing, backdrop));
                        assertTrue("ink=" + Integer.toHexString(foreground) + ": " + ratio, ratio >= 4.5);
                    }
                }
            }
        }
    }

    @Test public void backingPolarityFollowsTheInk() {
        assertEquals(0x000000, ContrastInk.backing(0xfff4f1ea) & 0xffffff);
        assertEquals(0xffffff, ContrastInk.backing(0xff252422) & 0xffffff);
        assertTrue((ContrastInk.backing(0xfff4f1ea) >>> 24) < 255);
        assertTrue((ContrastInk.backing(0xff252422) >>> 24) < 255);
    }
}
