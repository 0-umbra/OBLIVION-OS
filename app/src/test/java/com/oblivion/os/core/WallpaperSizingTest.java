package com.oblivion.os.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class WallpaperSizingTest {
    @Test public void largeImageIsBoundedBeforeDecode() {
        assertEquals(4, WallpaperSizing.sampleSize(3840, 2160, 1440));
        assertEquals(8, WallpaperSizing.sampleSize(3000, 5000, 640));
        assertEquals(1, WallpaperSizing.sampleSize(720, 1440, 1440));
        assertEquals(2, WallpaperSizing.sampleSize(1441, 810, 1440));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsMalformedImageDimensions() {
        WallpaperSizing.sampleSize(-1, 500, 640);
    }

    @Test public void boundsRenderSizeWithoutRejectingLargeSources() {
        assertArrayEquals(new int[]{1440, 810}, WallpaperSizing.fitInside(3840, 2160, 1440));
        assertArrayEquals(new int[]{405, 720}, WallpaperSizing.fitInside(2160, 3840, 720));
        assertArrayEquals(new int[]{720, 405}, WallpaperSizing.fitInside(1920, 1080, 720));
        assertArrayEquals(new int[]{320, 200}, WallpaperSizing.fitInside(320, 200, 720));
        assertArrayEquals(new int[]{1, 640}, WallpaperSizing.fitInside(1, Integer.MAX_VALUE, 640));
    }
}
