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

    /** Decode for the visible center crop, with both an edge and a pixel budget. */
    public static int[] forViewport(int width, int height, int viewportWidth, int viewportHeight,
                                    int maxEdge, int maxPixels) {
        if (width <= 0 || height <= 0 || maxEdge <= 0 || maxPixels <= 0) {
            throw new IllegalArgumentException("Invalid image budget");
        }
        double target = viewportWidth > 0 && viewportHeight > 0
                ? Math.max((double)viewportWidth / width, (double)viewportHeight / height) : 1d;
        double scale = Math.min(Math.min(1d, target), Math.min((double)maxEdge / Math.max(width, height),
                Math.sqrt(maxPixels / ((double)width * height))));
        return new int[]{Math.max(1, (int)(width * scale)), Math.max(1, (int)(height * scale))};
    }

    /** Centered crop matching a target aspect ratio without stretching the image. */
    public static int[] centerCrop(int width, int height, int targetWidth, int targetHeight) {
        int croppedWidth = Math.max(1, (int)Math.min(width, (long)height * targetWidth / targetHeight));
        int croppedHeight = Math.max(1, (int)Math.min(height, (long)width * targetHeight / targetWidth));
        int x = (width - croppedWidth) / 2;
        int y = (height - croppedHeight) / 2;
        return new int[]{x, y, x + croppedWidth, y + croppedHeight};
    }

    /** The smallest uniform scale that fills the viewport. Never stretches content. */
    public static double fillScale(int width, int height, int viewportWidth, int viewportHeight) {
        return Math.max((double) viewportWidth / width, (double) viewportHeight / height);
    }

    /** Effects on low-RAM devices render in a bounded layer; the decoder source is unchanged. */
    public static int[] videoLayer(int width, int height, boolean lowRam, boolean blurActive) {
        return fitInside(width, height, lowRam && blurActive ? 720 : Math.max(width, height));
    }

    public static int[] fitInside(int width, int height, int maxEdge) {
        if (width <= 0 || height <= 0 || maxEdge <= 0) throw new IllegalArgumentException("Invalid media bounds");
        double scale = Math.min(1d, (double)maxEdge / Math.max(width, height));
        return new int[]{Math.max(1, (int)Math.round(width * scale)), Math.max(1, (int)Math.round(height * scale))};
    }
}
