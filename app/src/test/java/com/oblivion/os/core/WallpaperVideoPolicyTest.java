package com.oblivion.os.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class WallpaperVideoPolicyTest {
    @Test public void durationIsInclusiveAndUsesMicroseconds() {
        assertFalse(WallpaperVideoPolicy.validDuration(0));
        assertTrue(WallpaperVideoPolicy.validDuration(1));
        assertTrue(WallpaperVideoPolicy.validDuration(30_000_000));
        assertFalse(WallpaperVideoPolicy.validDuration(30_000_001));
    }

    @Test public void highRateAnd4kArePreparationCandidates() {
        assertTrue(WallpaperVideoPolicy.direct(1920, 1080, 30));
        assertTrue(WallpaperVideoPolicy.direct(1280, 720, 24));
        assertFalse(WallpaperVideoPolicy.direct(1920, 1080, 60));
        assertFalse(WallpaperVideoPolicy.direct(3840, 2160, 90));
        assertTrue(WallpaperVideoPolicy.safeSource(3840, 2160, 90));
        assertFalse(WallpaperVideoPolicy.safeSource(7680, 4320, 30));
    }

    @Test public void outputTargetsScaleBothAxesAndDoNotUpscaleOrdinaryInputs() {
        assertEquals(480, WallpaperVideoPolicy.outputHeight(3840, 2160, true));
        assertEquals(854, WallpaperVideoPolicy.outputHeight(2160, 3840, true));
        assertEquals(720, WallpaperVideoPolicy.outputHeight(1920, 1080, false));
        assertEquals(360, WallpaperVideoPolicy.outputHeight(640, 360, false));
    }
}
