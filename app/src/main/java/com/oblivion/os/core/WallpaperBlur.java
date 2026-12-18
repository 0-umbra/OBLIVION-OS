package com.oblivion.os.core;

/** Two cheap separable box passes on a small poster, never on a live Surface. */
public final class WallpaperBlur {
    public static final int MAX_EDGE = 288;

    private WallpaperBlur() {}

    public static int radius(int percent, int width, int height) {
        int maxRadius = Math.max(1, Math.min(24, Math.min(width, height) / 8));
        return (HomeWallpaperStore.clampBlur(percent) * maxRadius + 99) / 100;
    }

    public static void apply(int[] argb, int width, int height, int percent) {
        if (width <= 0 || height <= 0 || width > MAX_EDGE || height > MAX_EDGE || argb.length != width * height) {
            throw new IllegalArgumentException("Blur requires a bounded wallpaper poster");
        }
        int radius = radius(percent, width, height);
        if (radius == 0) return;
        int[] scratch = new int[argb.length];
        for (int pass = 0; pass < 2; pass++) {
            for (int row = 0; row < height; row++) blurLine(argb, scratch, row * width, 1, width, radius);
            for (int col = 0; col < width; col++) blurLine(scratch, argb, col, width, height, radius);
        }
    }

    private static void blurLine(int[] in, int[] out, int start, int stride, int length, int radius) {
        int a = 0, r = 0, g = 0, b = 0;
        int count = radius * 2 + 1;
        for (int i = -radius; i <= radius; i++) {
            int pixel = in[start + Math.max(0, Math.min(length - 1, i)) * stride];
            a += pixel >>> 24;
            r += (pixel >>> 16) & 255;
            g += (pixel >>> 8) & 255;
            b += pixel & 255;
        }
        for (int i = 0; i < length; i++) {
            out[start + i * stride] = ((a / count) << 24) | ((r / count) << 16) | ((g / count) << 8) | (b / count);
            int leaving = in[start + Math.max(0, i - radius) * stride];
            int entering = in[start + Math.min(length - 1, i + radius + 1) * stride];
            a += (entering >>> 24) - (leaving >>> 24);
            r += ((entering >>> 16) & 255) - ((leaving >>> 16) & 255);
            g += ((entering >>> 8) & 255) - ((leaving >>> 8) & 255);
            b += (entering & 255) - (leaving & 255);
        }
    }
}
