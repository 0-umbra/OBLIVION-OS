package com.oblivion.os.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class WallpaperMemoryRecoveryTest {
    private static final long MIB = 1024 * 1024;
    private final WallpaperMemoryRecovery state = new WallpaperMemoryRecovery();

    @Test public void criticalTrimNeedsQuietPeriodAndTwoSeparatedHealthySamples() {
        assertFalse(state.isBlocked());
        state.critical(1000);
        assertTrue(state.isBlocked());
        assertEquals(6000, state.delayBeforeSample(1000));
        assertFalse(state.sample(6999, false, 400 * MIB, 100 * MIB));
        assertFalse(state.sample(7000, false, 400 * MIB, 100 * MIB));
        assertFalse(state.sample(9999, false, 400 * MIB, 100 * MIB));
        assertTrue(state.sample(10000, false, 400 * MIB, 100 * MIB));
        assertFalse(state.isBlocked());
    }

    @Test public void pressureOrNewCriticalEventResetsRecovery() {
        state.critical(0);
        assertFalse(state.sample(6000, false, 400 * MIB, 100 * MIB));
        assertFalse(state.sample(9000, true, 400 * MIB, 100 * MIB));
        assertFalse(state.sample(12000, false, 125 * MIB, 100 * MIB));
        assertFalse(state.sample(15000, false, 400 * MIB, 0));
        assertFalse(state.sample(18000, false, 400 * MIB, 100 * MIB));
        state.critical(19000);
        assertFalse(state.sample(24999, false, 400 * MIB, 100 * MIB));
        assertFalse(state.sample(25000, false, 400 * MIB, 100 * MIB));
        assertTrue(state.sample(28000, false, 400 * MIB, 100 * MIB));
    }
}
