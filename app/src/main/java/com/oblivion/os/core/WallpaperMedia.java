package com.oblivion.os.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;

import androidx.preference.PreferenceManager;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Launcher assets and SAF grants only. Never reads or writes the guest prefix. */
public final class WallpaperMedia {
    public static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> new Thread(r, "wallpaper-io"));
    public static final int MAX_IMAGE_EDGE = 1440;
    private static final String DEFAULT_ART = "wallpapers/" + WineThemeManager.DEFAULT_WALLPAPER_ID + "/image.png";

    private WallpaperMedia() {}

    public static boolean isLowRam(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        return manager != null && manager.isLowRamDevice();
    }

    public static Bitmap decodeImage(Context context, Uri uri, int maxEdge) throws IOException {
        if (uri != null && Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri), (decoder, info, source) -> {
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                float scale = Math.min(1f, (float)maxEdge / Math.max(w, h));
                decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
            });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = openImage(context, uri)) { BitmapFactory.decodeStream(input, null, options); }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Image has no decodable bounds");
        options.inSampleSize = WallpaperSizing.sampleSize(options.outWidth, options.outHeight, maxEdge);
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        try (InputStream input = openImage(context, uri)) {
            Bitmap bitmap = BitmapFactory.decodeStream(input, null, options);
            if (bitmap == null) throw new IOException("Image decode failed");
            return bitmap;
        }
    }

    private static InputStream openImage(Context context, Uri uri) throws IOException {
        InputStream input = uri == null ? context.getAssets().open(DEFAULT_ART) : context.getContentResolver().openInputStream(uri);
        if (input == null) throw new FileNotFoundException("Image stream missing");
        return input;
    }

    /** Read one small poster; no repeated seeks or full-size Bitmap extraction. */
    public static Bitmap decodeVideoPoster(Context context, Uri uri, int maxEdge) throws IOException {
        if (Build.VERSION.SDK_INT < 27) throw new IOException("Scaled video frames require Android 8.1+");
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(context, uri);
            int w = readInt(metadata, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            int h = readInt(metadata, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            int duration = readInt(metadata, MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (!WallpaperSizing.supportsVideo(w, h) || duration <= 0) throw new IOException("Use a playable video up to 1080p");
            int rotate = readInt(metadata, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rotate == 90 || rotate == 270) { int oldW = w; w = h; h = oldW; }
            float scale = Math.min(1f, (float) maxEdge / Math.max(w, h));
            Bitmap poster = metadata.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
            if (poster == null) throw new IOException("No playable video frame");
            return poster;
        }
        catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("Video decode failed", e);
        }
        finally {
            metadata.release();
        }
    }

    private static int readInt(MediaMetadataRetriever metadata, int key) {
        String value = metadata.extractMetadata(key);
        return value != null ? Integer.parseInt(value) : 0;
    }

    public static Bitmap validate(Context context, Uri uri, int type) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("Choose a document from Android's picker");
        String mime = context.getContentResolver().getType(uri);
        if (mime != null && !"application/octet-stream".equals(mime.toLowerCase(Locale.ROOT)) &&
                HomeWallpaperStore.typeForMime(mime) != type) throw new IOException("The selected document does not match the requested media type");
        return type == HomeWallpaperStore.TYPE_VIDEO ? decodeVideoPoster(context, uri, 576) : decodeImage(context, uri, 768);
    }

    private static boolean hasReadGrant(Context context, Uri uri) {
        for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
            if (permission.isReadPermission() && permission.getUri().equals(uri)) return true;
        }
        return false;
    }

    private static void releaseGrant(Context context, Uri uri) {
        if (uri == null || !hasReadGrant(context, uri)) return;
        try { context.getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) { /* Already revoked by the document provider. */ }
    }

    /** Commit URI, type and dim together, only after a durable read grant and a fresh open. */
    public static void apply(Context context, Uri uri, int type, int dim) throws IOException {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String previousUri = preferences.getString(HomeWallpaperStore.KEY_URI, "");
        boolean acquired = false;
        boolean committed = false;
        try {
            if (uri != null) {
                if (!hasReadGrant(context, uri)) {
                    context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    acquired = true;
                }
                if (!hasReadGrant(context, uri)) throw new IOException("Document provider did not retain read permission");
                try (android.content.res.AssetFileDescriptor file = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                    if (file == null) throw new FileNotFoundException("Wallpaper was moved or removed");
                }
            }
            committed = preferences.edit().putString(HomeWallpaperStore.KEY_URI, uri == null ? "" : uri.toString())
                    .putInt(HomeWallpaperStore.KEY_TYPE, uri == null ? HomeWallpaperStore.TYPE_DEFAULT : type)
                    .putInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.clampDim(dim)).commit();
            if (!committed) throw new IOException("Could not save wallpaper preferences");
        }
        finally {
            if (!committed && acquired && !uri.toString().equals(previousUri)) releaseGrant(context, uri);
        }
        if (!previousUri.isEmpty() && (uri == null || !previousUri.equals(uri.toString()))) {
            releaseGrant(context, Uri.parse(previousUri));
        }
    }
}
