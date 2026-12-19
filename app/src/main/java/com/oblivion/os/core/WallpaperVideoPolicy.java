package com.oblivion.os.core;

/** Import limits, separate from the resource policy used by the Home renderer. */
final class WallpaperVideoPolicy {
    static final long MAX_DURATION_US = 30_000_000L;
    static final int MAX_FPS = 30;

    private WallpaperVideoPolicy() {}

    static boolean validDuration(long durationUs) {
        return durationUs > 0 && durationUs <= MAX_DURATION_US;
    }

    static boolean safeSource(int width, int height, float fps) {
        return width > 0 && height > 0 && width <= 4096 && height <= 4096
                && (long)width * height <= 4096L * 2160 && fps <= 120f;
    }

    static boolean direct(int width, int height, float fps) {
        return HomeWallpaperStore.fitsLowRamVideoBudget(width, height, fps);
    }

    /** Bound short and long edges for portrait as well as landscape without padding. */
    static int outputHeight(int width, int height, boolean lowRam) {
        int shortEdge = lowRam ? 480 : 720;
        int longEdge = lowRam ? 854 : 1280;
        double scale = Math.min(1d, Math.min(shortEdge / (double)Math.min(width, height),
                longEdge / (double)Math.max(width, height)));
        return Math.max(2, ((int)(height * scale)) & ~1);
    }
}
