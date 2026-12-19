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
    @Test public void usesEnoughPixelsForTheVisibleCenterCrop() {
        int pixels = 4 * 1024 * 1024;
        assertArrayEquals(new int[]{1920, 1080}, WallpaperSizing.forViewport(3840, 2160, 1920, 1080, 3840, pixels));
        assertArrayEquals(new int[]{1600, 1200}, WallpaperSizing.forViewport(3200, 2400, 1600, 720, 3840, pixels));
        int[] large = WallpaperSizing.forViewport(12000, 7500, 4096, 2160, 3840, pixels);
        assertTrue(large[0] * large[1] <= pixels);
        assertArrayEquals(new int[]{640, 480}, WallpaperSizing.forViewport(640, 480, 1920, 1080, 3840, pixels));
    }

    @Test public void cropsGuestImagesWithoutStretching() {
        assertArrayEquals(new int[]{0, 656, 1080, 1263}, WallpaperSizing.centerCrop(1080, 1920, 1920, 1080));
        assertArrayEquals(new int[]{656, 0, 1263, 1080}, WallpaperSizing.centerCrop(1920, 1080, 1080, 1920));
    }
    @Test
    public void goBlurBoundsOnlyTheLayerAndZeroBlurRestoresFullViewport() {
        assertArrayEquals(new int[]{720, 324}, WallpaperSizing.videoLayer(1600, 720, true, true));
        assertArrayEquals(new int[]{324, 720}, WallpaperSizing.videoLayer(720, 1600, true, true));
        assertArrayEquals(new int[]{640, 360}, WallpaperSizing.videoLayer(640, 360, true, true));
        assertArrayEquals(new int[]{1600, 720}, WallpaperSizing.videoLayer(1600, 720, true, false));
        assertArrayEquals(new int[]{1600, 720}, WallpaperSizing.videoLayer(1600, 720, false, true));
    }
    @Test public void fillScaleIsTheMinimumUniformScaleWithoutLetterboxing() {
        assertEquals(1.25, WallpaperSizing.fillScale(1280, 720, 1600, 720), .00001);
        assertEquals(1.15, WallpaperSizing.fillScale(1280, 720, 1472, 328), .00001);
        assertEquals(2.22222, WallpaperSizing.fillScale(720, 404, 1600, 720), .00001);
        assertEquals(5.0 / 6, WallpaperSizing.fillScale(1920, 1080, 1600, 720), .00001);
        assertEquals(1.0, WallpaperSizing.fillScale(720, 1280, 480, 1280), .00001);
    }
}
