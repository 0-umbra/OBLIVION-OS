package com.oblivion.os.core;

/** Contrast of palette ink over a local black or white backing, not over a panel fill. */
public final class ContrastInk {
    private static final double[] LINEAR = new double[256];
    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double s = i / 255.0;
            LINEAR[i] = s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
        }
    }

    private ContrastInk() {}

    public static double luminance(int rgb) {
        return .2126 * LINEAR[(rgb >>> 16) & 255] + .7152 * LINEAR[(rgb >>> 8) & 255] + .0722 * LINEAR[rgb & 255];
    }

    public static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
    }

    /** Composites an ARGB backing over an opaque sRGB pixel, conservatively rounded. */
    public static int composite(int backing, int backdrop) {
        int alpha = backing >>> 24;
        int out = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (backing >>> shift) & 255, b = (backdrop >>> shift) & 255;
            int n = a * alpha + b * (255 - alpha);
            // Round towards the brightest possible background for dark backing and vice versa.
            out |= ((n + (a == 0 ? 254 : 0)) / 255) << shift;
        }
        return out;
    }

    public static int backing(int foreground) {
        double light = luminance(foreground);
        boolean black = (light + .05) / .05 >= 1.05 / (light + .05);
        int rgb = black ? 0 : 0x00ffffff;
        int lo = 0, hi = 255;
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            int over = composite((mid << 24) | rgb, black ? 0xffffffff : 0xff000000);
            if (contrast(foreground, over) >= 4.5 && (black ? luminance(over) < light : luminance(over) > light)) hi = mid;
            else lo = mid + 1;
        }
        // A small margin protects against renderer blend/rounding differences.
        return (Math.min(255, lo + 2) << 24) | rgb;
    }
}
