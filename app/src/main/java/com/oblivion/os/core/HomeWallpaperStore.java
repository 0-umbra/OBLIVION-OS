package com.oblivion.os.core;

/**
 * Persistence contract for the OBLIVION launcher home wallpaper (the
 * background behind the Containers home). Deliberately free of Android
 * types so the validation/persistence rules are unit-testable on the JVM:
 * production code adapts {@link android.content.SharedPreferences} through
 * {@link Backing}.
 *
 * The home wallpaper is fully independent from the Windows guest desktop
 * wallpaper ({@link WineThemeManager}), which is stored per container.
 */
public final class HomeWallpaperStore {
    public static final String KEY_URI = "home_wallpaper_uri";
    public static final String KEY_TYPE = "home_wallpaper_type";
    public static final String KEY_DIM = "home_wallpaper_dim";
    public static final String KEY_BLUR = "home_wallpaper_blur";

    public static final int TYPE_DEFAULT = 0;
    public static final int TYPE_IMAGE = 1;
    public static final int TYPE_VIDEO = 2;

    /** Default seat so panels read over bright wallpapers (14%). */
    public static final int DEFAULT_DIM = 14;
    public static final int MIN_DIM = 0;
    public static final int MAX_DIM = 60;
    public static final int DEFAULT_BLUR = 0;
    public static final int MAX_BLUR = 100;

    /** Minimal key/value surface (SharedPreferences in production). */
    public interface Backing {
        String getString(String key, String defaultValue);
        void putString(String key, String value);
        int getInt(String key, int defaultValue);
        void putInt(String key, int value);
    }

    private final Backing backing;

    public HomeWallpaperStore(Backing backing) {
        if (backing == null) throw new IllegalArgumentException("backing == null");
        this.backing = backing;
    }

    /** Returns the persisted uri, or null when the default is active. */
    public String getUri() {
        String uri = backing.getString(KEY_URI, "");
        return uri == null || uri.isEmpty() ? null : uri;
    }

    /** Persists the uri; null/empty clears back to the default wallpaper. */
    public void setUri(String uri) {
        backing.putString(KEY_URI, uri == null ? "" : uri);
    }

    public int getType() {
        int type = backing.getInt(KEY_TYPE, TYPE_DEFAULT);
        return type == TYPE_IMAGE || type == TYPE_VIDEO ? type : TYPE_DEFAULT;
    }

    public void setType(int type) {
        backing.putInt(KEY_TYPE,
            type == TYPE_IMAGE || type == TYPE_VIDEO ? type : TYPE_DEFAULT);
    }

    /** Dim percentage clamped to [MIN_DIM, MAX_DIM], default DEFAULT_DIM. */
    public int getDim() {
        return clampDim(backing.getInt(KEY_DIM, DEFAULT_DIM));
    }

    public void setDim(int dim) {
        backing.putInt(KEY_DIM, clampDim(dim));
    }

    public static int clampDim(int dim) {
        return Math.max(MIN_DIM, Math.min(MAX_DIM, dim));
    }

    public int getBlur() {
        return clampBlur(backing.getInt(KEY_BLUR, DEFAULT_BLUR));
    }

    public void setBlur(int blur) { backing.putInt(KEY_BLUR, clampBlur(blur)); }

    public static int clampBlur(int blur) { return Math.max(0, Math.min(MAX_BLUR, blur)); }

    public static boolean usesVideoPoster(boolean canBlurLive, int blur) {
        return !canBlurLive && clampBlur(blur) != DEFAULT_BLUR;
    }

    /** Low-RAM devices may play ordinary clips; bound the source buffers, not the imported file. */
    public static boolean fitsLowRamVideoBudget(int width, int height, float fps) {
        return width > 0 && height > 0 && Math.max(width, height) <= 1920
                && (long) width * height <= 1920L * 1080 && fps <= 32f;
    }

    /** True when a custom wallpaper (image or video) is active. */
    public boolean isCustom() {
        return getUri() != null && getType() != TYPE_DEFAULT;
    }

    /** Clears the custom selection back to the packaged default. */
    public void clear() {
        setUri(null);
        setType(TYPE_DEFAULT);
    }

    /** Validates a picked uri + mime type; returns TYPE_* or TYPE_DEFAULT. */
    public static int typeForMime(String mimeType) {
        if (mimeType == null) return TYPE_DEFAULT;
        String mime = mimeType.toLowerCase(java.util.Locale.ROOT);
        if (mime.startsWith("image/")) return TYPE_IMAGE;
        if (mime.startsWith("video/")) return TYPE_VIDEO;
        return TYPE_DEFAULT;
    }
}
