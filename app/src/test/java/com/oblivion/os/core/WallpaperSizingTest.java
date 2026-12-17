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

    @Test public void capsVideoResolutionInEitherOrientation() {
        assertTrue(WallpaperSizing.supportsVideo(1920, 1080));
        assertTrue(WallpaperSizing.supportsVideo(1080, 1920));
        assertFalse(WallpaperSizing.supportsVideo(3840, 2160));
        assertFalse(WallpaperSizing.supportsVideo(1920, 1200));
        assertFalse(WallpaperSizing.supportsVideo(0, 720));
    }
}
