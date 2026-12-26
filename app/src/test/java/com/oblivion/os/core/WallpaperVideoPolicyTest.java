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
        assertEquals(852, WallpaperVideoPolicy.outputHeight(2160, 3840, true));
        assertEquals(720, WallpaperVideoPolicy.outputHeight(1920, 1080, false));
        assertEquals(360, WallpaperVideoPolicy.outputHeight(640, 360, false));
    }

    @Test public void displayTierPreserves720pAndOnlyOptsInOnSuitableDisplays() {
        assertTrue(WallpaperVideoPolicy.tryDisplayQuality(true, 720, 1600));
        assertTrue(WallpaperVideoPolicy.tryDisplayQuality(true, 1600, 720));
        assertFalse(WallpaperVideoPolicy.tryDisplayQuality(true, 960, 540));
        assertFalse(WallpaperVideoPolicy.tryDisplayQuality(false, 1920, 1080));
        assertEquals(720, WallpaperVideoPolicy.outputHeight(1280, 720, false));
    }

    @Test public void exportBitrateScalesWithPixelsAndFrameRateWithinFileBudget() {
        assertEquals(4_423_680, WallpaperVideoPolicy.targetBitrate(1280, 720, 720, 30, false));
        assertTrue(WallpaperVideoPolicy.targetBitrate(1280, 720, 720, 24, false) < 4_423_680);
        assertEquals(4_423_680, WallpaperVideoPolicy.targetBitrate(1280, 720, 720, 60, false));
        assertEquals(1_500_000, WallpaperVideoPolicy.targetBitrate(1280, 720, 480, 30, true));
        assertTrue(WallpaperVideoPolicy.targetBitrate(1920, 1080, 1080, 30, false) * 30L / 8 < 24L * 1024 * 1024);
    }
}
