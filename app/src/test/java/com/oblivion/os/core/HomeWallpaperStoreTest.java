package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * Regression tests for the home (launcher background) wallpaper persistence
 * contract: keys, defaults, clamping, validation and clearing. Runs on the
 * JVM with a fake backing store — no Android types involved.
 */
public class HomeWallpaperStoreTest {
    private static class FakeBacking implements HomeWallpaperStore.Backing {
        final Map<String, Object> values = new HashMap<>();

        @Override
        public String getString(String key, String defaultValue) {
            Object value = values.get(key);
            return value instanceof String ? (String)value : defaultValue;
        }

        @Override
        public void putString(String key, String value) {
            values.put(key, value);
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Object value = values.get(key);
            return value instanceof Integer ? (Integer)value : defaultValue;
        }

        @Override
        public void putInt(String key, int value) {
            values.put(key, value);
        }
    }

    private FakeBacking backing;
    private HomeWallpaperStore store;

    @Before
    public void setUp() {
        backing = new FakeBacking();
        store = new HomeWallpaperStore(backing);
    }

    @Test
    public void defaultsMatchContract() {
        assertNull(store.getUri());
        assertEquals(HomeWallpaperStore.TYPE_DEFAULT, store.getType());
        assertEquals(HomeWallpaperStore.DEFAULT_DIM, store.getDim());
        assertFalse(store.isCustom());
    }

    @Test
    public void persistsUriTypeAndDimAcrossInstances() {
        store.setUri("content://media/external/images/media/42");
        store.setType(HomeWallpaperStore.TYPE_IMAGE);
        store.setDim(30);

        // Simulate an app restart: a fresh store over the same preferences.
        HomeWallpaperStore reloaded = new HomeWallpaperStore(backing);
        assertEquals("content://media/external/images/media/42", reloaded.getUri());
        assertEquals(HomeWallpaperStore.TYPE_IMAGE, reloaded.getType());
        assertEquals(30, reloaded.getDim());
        assertTrue(reloaded.isCustom());
    }

    @Test
    public void blurIsIndependentAndRestored() {
        assertEquals(0, store.getBlur());
        for (int blur : new int[]{0, 25, 50, 75, 100}) {
            store.setBlur(blur);
            assertEquals(blur, new HomeWallpaperStore(backing).getBlur());
            assertEquals(HomeWallpaperStore.DEFAULT_DIM, store.getDim());
        }
        store.setBlur(-1);
        assertEquals(0, store.getBlur());
        store.setBlur(101);
        assertEquals(100, store.getBlur());
    }

    @Test
    public void lowRamAllowsBoundedVideoAndBlurDegradesOnlyWhenNeeded() {
        assertFalse(HomeWallpaperStore.usesVideoPoster(false, 0));
        assertTrue(HomeWallpaperStore.usesVideoPoster(false, 25));
        assertFalse(HomeWallpaperStore.usesVideoPoster(true, 25));
        assertTrue(HomeWallpaperStore.fitsLowRamVideoBudget(1920, 1080, 30));
        assertTrue(HomeWallpaperStore.fitsLowRamVideoBudget(720, 1280, 0));
        assertFalse(HomeWallpaperStore.fitsLowRamVideoBudget(3840, 2160, 24));
        assertFalse(HomeWallpaperStore.fitsLowRamVideoBudget(1280, 720, 60));
        assertFalse(HomeWallpaperStore.fitsLowRamVideoBudget(0, 720, 30));
    }

    @Test
    public void dimIsClampedToValidRange() {
        store.setDim(-5);
        assertEquals(HomeWallpaperStore.MIN_DIM, store.getDim());

        store.setDim(999);
        assertEquals(HomeWallpaperStore.MAX_DIM, store.getDim());

        store.setDim(HomeWallpaperStore.DEFAULT_DIM);
        assertEquals(14, store.getDim());
    }

    @Test
    public void corruptStoredValuesFallBackToDefaults() {
        backing.putInt(HomeWallpaperStore.KEY_TYPE, 99);
        backing.putInt(HomeWallpaperStore.KEY_DIM, -40);
        backing.putString(HomeWallpaperStore.KEY_URI, "");

        assertEquals(HomeWallpaperStore.TYPE_DEFAULT, store.getType());
        assertEquals(HomeWallpaperStore.MIN_DIM, store.getDim());
        assertNull(store.getUri());
        assertFalse(store.isCustom());
    }

    @Test
    public void clearRestoresDefaultWallpaper() {
        store.setUri("content://media/external/video/media/7");
        store.setType(HomeWallpaperStore.TYPE_VIDEO);
        store.setDim(50);

        store.clear();

        assertNull(store.getUri());
        assertEquals(HomeWallpaperStore.TYPE_DEFAULT, store.getType());
        // Dim is an independent preference and survives clearing the source.
        assertEquals(50, store.getDim());
        assertFalse(store.isCustom());
    }

    @Test
    public void typeForMimeMapsImagesAndVideosOnly() {
        assertEquals(HomeWallpaperStore.TYPE_IMAGE, HomeWallpaperStore.typeForMime("image/png"));
        assertEquals(HomeWallpaperStore.TYPE_IMAGE, HomeWallpaperStore.typeForMime("image/jpeg"));
        assertEquals(HomeWallpaperStore.TYPE_VIDEO, HomeWallpaperStore.typeForMime("video/mp4"));
        assertEquals(HomeWallpaperStore.TYPE_VIDEO, HomeWallpaperStore.typeForMime("video/x-matroska"));
        assertEquals(HomeWallpaperStore.TYPE_DEFAULT, HomeWallpaperStore.typeForMime("application/zip"));
        assertEquals(HomeWallpaperStore.TYPE_DEFAULT, HomeWallpaperStore.typeForMime(null));
    }

    @Test
    public void invalidStoredTypeNeverSelectsCustom() {
        store.setUri("content://media/external/images/media/1");
        backing.putInt(HomeWallpaperStore.KEY_TYPE, 0);
        // Type invalid/absent: the uri alone must not make it custom.
        assertEquals(HomeWallpaperStore.TYPE_DEFAULT, store.getType());
        assertFalse(store.isCustom());
    }
}
