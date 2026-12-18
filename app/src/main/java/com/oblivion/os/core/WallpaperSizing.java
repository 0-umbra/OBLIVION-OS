package com.oblivion.os.core;

/** Bound allocations to the display budget, not to the size of the source document. */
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

    public static int[] fitInside(int width, int height, int maxEdge) {
        if (width <= 0 || height <= 0 || maxEdge <= 0) throw new IllegalArgumentException("Invalid media bounds");
        double scale = Math.min(1d, (double)maxEdge / Math.max(width, height));
        return new int[]{Math.max(1, (int)Math.round(width * scale)), Math.max(1, (int)Math.round(height * scale))};
    }
}
