package com.oblivion.os.core;

/** Shared bounds for image decodes and video validation, independent of Android APIs. */
public final class WallpaperSizing {
    private WallpaperSizing() {}

    public static int sampleSize(int width, int height, int maxEdge) {
        if (width <= 0 || height <= 0 || maxEdge <= 0) throw new IllegalArgumentException("Invalid image bounds");
        int sample = 1;
        int edge = Math.max(width, height);
        while ((edge + (long) sample - 1) / sample > maxEdge) {
            if (sample == (1 << 30)) throw new IllegalArgumentException("Image bounds are too large");
            sample *= 2;
        }
        return sample;
    }

    public static boolean supportsVideo(int width, int height) {
        return width > 0 && height > 0 && Math.max(width, height) <= 1920 && Math.min(width, height) <= 1080;
    }
}
