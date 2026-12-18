package com.oblivion.os.core;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class WallpaperBlurTest {
    @Test public void progressivelySoftensAnEdgeWithoutChangingDimensions() {
        final int size = 128;
        int[] sharp = new int[size * size];
        for (int row = 0; row < size; row++) {
            Arrays.fill(sharp, row * size, row * size + size / 2, 0xff000000);
            Arrays.fill(sharp, row * size + size / 2, (row + 1) * size, 0xffffffff);
        }
        int previous = -1;
        for (int strength : new int[]{0, 25, 50, 75, 100}) {
            int[] preview = sharp.clone();
            WallpaperBlur.apply(preview, size, size, strength);
            if (strength == 0) assertArrayEquals(sharp, preview);
            int intensityAtEdge = preview[size * 32 + 57] & 255;
            assertTrue("strength " + strength, intensityAtEdge > previous);
            assertEquals(0xff000000, preview[0]);
            assertEquals(0xffffffff, preview[size - 1]);
            previous = intensityAtEdge;
        }
    }

    @Test public void translucentColorsAndThinPostersAreSafe() {
        int[] poster = {0x128054ff, 0x128054ff, 0x128054ff};
        int[] original = poster.clone();
        WallpaperBlur.apply(poster, 1, 3, 100);
        assertArrayEquals(original, poster);
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsFullSizeProcessing() {
        WallpaperBlur.apply(new int[1024], 1024, 1, 25);
    }
}
