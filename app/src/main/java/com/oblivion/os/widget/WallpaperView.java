package com.oblivion.os.widget;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.oblivion.os.core.HomeWallpaperStore;
import com.oblivion.os.core.ImageUtils;
import com.oblivion.os.core.WineThemeManager;

/**
 * Live wallpaper backdrop for the OBLIVION OS home screen.
 *
 * Sources, in priority order: a user-picked image or video uri (Settings →
 * Wallpaper, persisted through {@link HomeWallpaperStore}), otherwise the
 * packaged default artwork. Memory handling is deliberately conservative:
 * <ul>
 *   <li>every decode is bounds-checked and downsampled before use (never
 *       more than {@link #MAX_BITMAP_DIMENSION}px on the long side) and one
 *       shared bitmap slot is reused across instances;</li>
 *   <li>decoded frames are RGB_565 (half the footprint); video frames are
 *       rendered straight into a bounded RGB_565 bitmap at ~1.5 fps — no
 *       full-resolution video pipeline, one frame in flight;</li>
 *   <li>low-RAM devices skip the decode entirely;</li>
 *   <li>on {@link ComponentCallbacks2#TRIM_MEMORY_RUNNING_LOW} and above the
 *       animation stops and the current frame is kept (static fallback);</li>
 *   <li>on {@link ComponentCallbacks2#TRIM_MEMORY_BACKGROUND} and above the
 *       bitmap is recycled and the view draws a plain reference-void wash
 *       until the next foreground decode succeeds;</li>
 *   <li>frames are capped around 25 fps and stop whenever the view is not
 *       shown (an invisible view never requests video frames);</li>
 *   <li>after the frame is blitted, a cheap constant dim plus a pre-built
 *       top gradient seat the floating UI (no per-frame allocations, no
 *       blur);</li>
 *   <li>decoded frames are committed on the UI thread so a displayed bitmap
 *       is never recycled mid-draw.</li>
 * </ul>
 */
public class WallpaperView extends View {
    private static final String DEFAULT_WALLPAPER_ASSET =
        "wallpapers/" + WineThemeManager.DEFAULT_WALLPAPER_ID + "/image.png";
    private static final int MAX_BITMAP_DIMENSION = 1600;
    private static final float OVERSCAN = 1.10f;        // zoom headroom for the drift
    private static final long DRIFT_PERIOD_MS = 60000L; // full there-and-back cycle
    private static final long FRAME_INTERVAL_MS = 40L;  // frame cap (~25 fps)
    private static final long VIDEO_FRAME_INTERVAL_US = 666_000L; // ~1.5 fps
    private static final int FALLBACK_COLOR = Color.rgb(14, 13, 20); // reference void #0E0D14
    // Reference wallpaper treatment: a light overall seat so panels read, plus
    // a top scrim behind the status bar / floating toolbar.
    private static final int TOP_SCRIM_START = 0x73000000; // 45% black
    private static final int TOP_SCRIM_END = 0x00000000;
    private static final float TOP_SCRIM_HEIGHT_DP = 132f;

    private static final Object DECODE_LOCK = new Object();
    private static final java.util.concurrent.ExecutorService DECODE_EXECUTOR =
        java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile Bitmap cachedBitmap; // one shared, bounded frame
    private static Bitmap pendingFrame;          // decoded off-thread, committed in onDraw
    private static String pendingKey;
    private static String decodedKey;            // which source the slot holds
    private static boolean decodeInFlight;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint topScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix drawMatrix = new Matrix();
    private boolean staticMode; // true while animation is suspended
    private long driftStartUptime;
    private float topScrimHeight;

    // Per-instance source. The home screen reads the persisted preference;
    // the settings preview pins an explicit source via setSource().
    private boolean explicitSource;
    private String sourceUri;
    private int sourceType = HomeWallpaperStore.TYPE_DEFAULT;
    private int dimColor = (HomeWallpaperStore.DEFAULT_DIM * 255 / 100) << 24;

    // Video playback state (only touched on DECODE_EXECUTOR + UI thread).
    private MediaMetadataRetriever videoRetriever;
    private long videoPositionUs;
    private long videoDurationUs;
    private volatile boolean frameRequestPending;
    private long nextVideoStepUptime;

    private final ComponentCallbacks2 componentCallbacks = new ComponentCallbacks2() {
        @Override
        public void onConfigurationChanged(@NonNull Configuration newConfig) {}

        @Override
        public void onLowMemory() {
            // Extreme pressure: drop to the static fallback immediately.
            handleTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
        }

        @Override
        public void onTrimMemory(int level) { handleTrimMemory(level); }
    };

    public WallpaperView(Context context) {
        this(context, null);
    }

    public WallpaperView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public WallpaperView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setWillNotDraw(false);
    }

    /**
     * Pins an explicit source (used by the settings preview). Pass
     * {@link HomeWallpaperStore#TYPE_DEFAULT} with a null uri to show the
     * packaged artwork.
     */
    public void setSource(@Nullable String uri, int type) {
        explicitSource = true;
        sourceUri = type == HomeWallpaperStore.TYPE_DEFAULT ? null : uri;
        sourceType = type == HomeWallpaperStore.TYPE_IMAGE || type == HomeWallpaperStore.TYPE_VIDEO
            ? type : HomeWallpaperStore.TYPE_DEFAULT;
        stopVideo();
        requestBitmap();
        invalidate();
    }

    /** Re-reads the persisted wallpaper + dim and refreshes the frame. */
    public void refreshFromPrefs() {
        if (!explicitSource) loadSourceFromPrefs();
        loadDimFromPrefs();
        requestBitmap();
        invalidate();
    }

    /** Forces a re-decode of the current source (after the user applies a new wallpaper). */
    public void reload() {
        synchronized (DECODE_LOCK) {
            decodedKey = null;
            if (pendingFrame != null) {
                if (!pendingFrame.isRecycled()) pendingFrame.recycle();
                pendingFrame = null;
                pendingKey = null;
            }
        }
        stopVideo();
        requestBitmap();
        invalidate();
    }

    public void setDimPercent(int percent) {
        if (percent < HomeWallpaperStore.MIN_DIM) percent = HomeWallpaperStore.MIN_DIM;
        if (percent > HomeWallpaperStore.MAX_DIM) percent = HomeWallpaperStore.MAX_DIM;
        dimColor = (percent * 255 / 100) << 24;
        invalidate();
    }

    private void loadSourceFromPrefs() {
        HomeWallpaperStore store = new HomeWallpaperStore(prefsBacking());
        sourceUri = store.getUri();
        sourceType = store.getType();
        if (sourceUri == null) sourceType = HomeWallpaperStore.TYPE_DEFAULT;
    }

    private void loadDimFromPrefs() {
        HomeWallpaperStore store = new HomeWallpaperStore(prefsBacking());
        setDimPercent(store.getDim());
    }

    private HomeWallpaperStore.Backing prefsBacking() {
        final SharedPreferences preferences =
            PreferenceManager.getDefaultSharedPreferences(getContext().getApplicationContext());
        return new HomeWallpaperStore.Backing() {
            @Override
            public String getString(String key, String defaultValue) {
                return preferences.getString(key, defaultValue);
            }

            @Override
            public void putString(String key, String value) {
                preferences.edit().putString(key, value).apply();
            }

            @Override
            public int getInt(String key, int defaultValue) {
                return preferences.getInt(key, defaultValue);
            }

            @Override
            public void putInt(String key, int value) {
                preferences.edit().putInt(key, value).apply();
            }
        };
    }

    private String sourceKey() {
        return sourceType + "|" + (sourceUri == null ? "" : sourceUri);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // Build the top scrim once per size; drawing reuses the shader.
        topScrimHeight = TOP_SCRIM_HEIGHT_DP * getResources().getDisplayMetrics().density;
        topScrimPaint.setShader(new android.graphics.LinearGradient(
            0f, 0f, 0f, topScrimHeight, TOP_SCRIM_START, TOP_SCRIM_END,
            android.graphics.Shader.TileMode.CLAMP));
    }

    /**
     * Low-memory handling. Also invoked through the app-wide
     * {@link ComponentCallbacks2} registered while this view is attached.
     */
    public void handleTrimMemory(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            staticMode = true;
            synchronized (DECODE_LOCK) {
                Bitmap bitmap = cachedBitmap;
                cachedBitmap = null;
                decodedKey = null;
                if (pendingFrame != null) {
                    if (!pendingFrame.isRecycled()) pendingFrame.recycle();
                    pendingFrame = null;
                    pendingKey = null;
                }
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            }
            stopVideo();
            invalidate();
        }
        else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            // Keep the decoded frame but stop animating (static fallback).
            staticMode = true;
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getContext().getApplicationContext().registerComponentCallbacks(componentCallbacks);
        driftStartUptime = SystemClock.uptimeMillis();
        if (!explicitSource) loadSourceFromPrefs();
        loadDimFromPrefs();
        requestBitmap();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        getContext().getApplicationContext().unregisterComponentCallbacks(componentCallbacks);
        stopVideo();
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            // Returning to the foreground: pick up wallpaper changes made in
            // Settings and resume the live treatment.
            staticMode = false;
            driftStartUptime = SystemClock.uptimeMillis();
            nextVideoStepUptime = 0;
            if (!explicitSource) loadSourceFromPrefs();
            loadDimFromPrefs();
            requestBitmap();
            invalidate();
        }
    }

    /** Releases the video retriever on the decode thread (FIFO-safe). */
    private void stopVideo() {
        if (videoRetriever == null && videoDurationUs == 0) return;
        DECODE_EXECUTOR.execute(() -> {
            if (videoRetriever != null) {
                try { videoRetriever.release(); } catch (Exception ignored) {}
                videoRetriever = null;
            }
            videoDurationUs = 0;
            videoPositionUs = 0;
        });
    }

    private void requestBitmap() {
        final String key = sourceKey();
        synchronized (DECODE_LOCK) {
            // Skip when this exact source already holds (or is about to hold)
            // the slot — including settled "|fallback" / "|failed" outcomes so
            // an unreadable file is not re-opened on every focus change.
            if (key.equals(decodedKey) || key.equals(pendingKey)
                || (decodedKey != null && decodedKey.startsWith(key + "|"))
                || (pendingKey != null && pendingKey.startsWith(key + "|"))
                || decodeInFlight) {
                return;
            }
            decodeInFlight = true;
        }

        final Context appContext = getContext().getApplicationContext();
        final String requestKey = key;
        final int requestType = sourceType;
        final String requestUri = sourceUri;
        DECODE_EXECUTOR.execute(() -> {
            Bitmap decoded = null;
            String decodedForKey = null;
            try {
                // Low-RAM devices skip decoding entirely (plain void wash) —
                // including the default-asset fallback.
                if (!isLowRamDevice(appContext)) {
                    decoded = decodeSource(appContext, requestType, requestUri);
                    if (decoded == null && requestType != HomeWallpaperStore.TYPE_DEFAULT) {
                        // Custom source unreadable: fall back to the default
                        // art (and remember the failure so we don't spin on it).
                        decoded = decodeDefault(appContext);
                        decodedForKey = requestKey + "|fallback";
                    }
                }
                if (decoded != null && decodedForKey == null) decodedForKey = requestKey;
            }
            catch (OutOfMemoryError ignored) {
                decoded = null;
            }
            catch (Exception ignored) {
                decoded = null;
            }

            synchronized (DECODE_LOCK) {
                decodeInFlight = false;
                if (decoded == null) {
                    if (requestType != HomeWallpaperStore.TYPE_DEFAULT) {
                        decodedForKey = requestKey + "|failed";
                    }
                }
                else {
                    pendingFrame = decoded;
                    pendingKey = decodedForKey;
                }
            }
            postInvalidate();
        });
    }

    private static boolean isLowRamDevice(Context context) {
        ActivityManager activityManager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        return activityManager != null && activityManager.isLowRamDevice();
    }

    /** Decodes the pinned source: default asset, picked image, or picked video. */
    private Bitmap decodeSource(Context context, int requestType, String requestUri) {
        if (requestType == HomeWallpaperStore.TYPE_IMAGE && requestUri != null) {
            return decodeImageUri(context, Uri.parse(requestUri));
        }
        if (requestType == HomeWallpaperStore.TYPE_VIDEO && requestUri != null) {
            return openVideoAndReadFirstFrame(context, Uri.parse(requestUri));
        }
        return decodeDefault(context);
    }

    private static Bitmap decodeDefault(Context context) {
        // Bounds pass so the real decode is downsampled to a bounded size.
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        ImageUtils.getBitmapFromAsset(context, DEFAULT_WALLPAPER_ASSET, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        int sampleSize = 1;
        while (bounds.outWidth / sampleSize > MAX_BITMAP_DIMENSION ||
               bounds.outHeight / sampleSize > MAX_BITMAP_DIMENSION) {
            sampleSize *= 2;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        options.inPreferredConfig = Bitmap.Config.RGB_565; // halves the footprint
        return ImageUtils.getBitmapFromAsset(context, DEFAULT_WALLPAPER_ASSET, options);
    }

    private static Bitmap decodeImageUri(Context context, Uri uri) {
        try {
            // Bounds pass from the content provider.
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.content.ContentResolver resolver = context.getContentResolver();
            try (java.io.InputStream in = resolver.openInputStream(uri)) {
                if (in == null) return null;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sampleSize = 1;
            while (bounds.outWidth / sampleSize > MAX_BITMAP_DIMENSION ||
                   bounds.outHeight / sampleSize > MAX_BITMAP_DIMENSION) {
                sampleSize *= 2;
            }

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize;
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            try (java.io.InputStream in = resolver.openInputStream(uri)) {
                if (in == null) return null;
                return BitmapFactory.decodeStream(in, null, options);
            }
        }
        catch (Exception e) {
            return null;
        }
    }

    /** Opens the video, reads its duration and renders the first bounded frame. */
    private Bitmap openVideoAndReadFirstFrame(Context context, Uri uri) {
        try {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            retriever.setDataSource(context, uri);
            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            videoDurationUs = duration != null ? Long.parseLong(duration) * 1000L : 0L;
            videoPositionUs = 0;

            Bitmap frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST);
            Bitmap bounded = frame != null ? renderBounded565(frame) : null;
            if (frame != null) frame.recycle();
            if (bounded == null) {
                try { retriever.release(); } catch (Exception ignored) {}
                return null;
            }
            videoRetriever = retriever;
            return bounded;
        }
        catch (Exception e) {
            return null;
        }
    }

    /** Renders any frame into a bounded RGB_565 bitmap in a single pass. */
    private static Bitmap renderBounded565(Bitmap frame) {
        int width = frame.getWidth();
        int height = frame.getHeight();
        if (width <= 0 || height <= 0) return null;
        float scale = Math.min(1f, (float)MAX_BITMAP_DIMENSION / Math.max(width, height));
        int targetWidth = Math.max(1, Math.round(width * scale));
        int targetHeight = Math.max(1, Math.round(height * scale));

        Bitmap target = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(target);
        Matrix matrix = new Matrix();
        matrix.setScale((float)targetWidth / width, (float)targetHeight / height);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(frame, matrix, paint);
        return target;
    }

    /** Asks the decode thread for the next video frame (one in flight). */
    private void requestVideoFrame() {
        if (frameRequestPending) return;
        frameRequestPending = true;
        final String requestKey = sourceKey();
        DECODE_EXECUTOR.execute(() -> {
            try {
                if (videoRetriever == null && sourceUri != null) {
                    // Re-create the retriever after a trim or first return.
                    openVideoAndReadFirstFrame(getContext().getApplicationContext(), Uri.parse(sourceUri));
                }
                if (videoRetriever != null) {
                    Bitmap frame = videoRetriever.getFrameAtTime(
                        videoPositionUs, MediaMetadataRetriever.OPTION_CLOSEST);
                    if (frame == null && videoPositionUs != 0) {
                        videoPositionUs = 0;
                        frame = videoRetriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST);
                    }
                    if (frame != null) {
                        Bitmap bounded = renderBounded565(frame);
                        frame.recycle();
                        if (bounded != null) {
                            synchronized (DECODE_LOCK) {
                                pendingFrame = bounded;
                                pendingKey = requestKey;
                            }
                        }
                    }
                    // Advance the playhead (~1.5 fps), looping at the end.
                    videoPositionUs += VIDEO_FRAME_INTERVAL_US;
                    if (videoDurationUs > 0 && videoPositionUs >= videoDurationUs) videoPositionUs = 0;
                }
            }
            catch (Exception ignored) {
            }
            frameRequestPending = false;
            postInvalidate();
        });
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        // Commit a frame decoded on the background thread. Runs on the UI
        // thread, so a bitmap that was just drawn is never recycled under us.
        synchronized (DECODE_LOCK) {
            Bitmap pending = pendingFrame;
            if (pending != null) {
                pendingFrame = null;
                Bitmap previous = cachedBitmap;
                cachedBitmap = pending;
                if (pendingKey != null) {
                    decodedKey = pendingKey;
                    pendingKey = null;
                }
                if (previous != null && previous != pending && !previous.isRecycled()) {
                    previous.recycle();
                }
            }
        }

        Bitmap bitmap = cachedBitmap;
        if (bitmap == null || bitmap.isRecycled()) {
            // Static fallback: plain reference-void wash, no allocation.
            canvas.drawColor(FALLBACK_COLOR);
            return;
        }

        float scale = Math.max((float)width / bitmap.getWidth(), (float)height / bitmap.getHeight()) * OVERSCAN;
        float scaledWidth = bitmap.getWidth() * scale;
        float scaledHeight = bitmap.getHeight() * scale;

        float dx = (width - scaledWidth) / 2f;
        float dy = (height - scaledHeight) / 2f;

        boolean animate = !staticMode && isShown();
        if (animate) {
            long elapsed = SystemClock.uptimeMillis() - driftStartUptime;
            float phase = (elapsed % DRIFT_PERIOD_MS) / (float)DRIFT_PERIOD_MS;
            float triangle = phase < 0.5f ? phase * 2f : (1f - phase) * 2f; // 0..1..0
            dx = (width - scaledWidth) * triangle; // slow pan across the overscan

            // Video: request the next bounded frame on the shared decode
            // thread. Only a visible, animated view ever steps the video.
            if (sourceType == HomeWallpaperStore.TYPE_VIDEO && sourceUri != null) {
                long now = SystemClock.uptimeMillis();
                if (now >= nextVideoStepUptime) {
                    nextVideoStepUptime = now + FRAME_INTERVAL_MS * 17; // ~1.5 fps
                    requestVideoFrame();
                }
            }
        }

        drawMatrix.reset();
        drawMatrix.setScale(scale, scale);
        drawMatrix.postTranslate(dx, dy);
        canvas.drawBitmap(bitmap, drawMatrix, bitmapPaint);

        // Reference integration: seat the floating surfaces, then scrim the
        // status-bar / toolbar band for legible white chrome. Both draws are
        // allocation-free steady state.
        canvas.drawColor(dimColor & 0xFF000000);
        if (topScrimHeight > 0f) canvas.drawRect(0f, 0f, width, topScrimHeight, topScrimPaint);

        if (animate) postInvalidateDelayed(FRAME_INTERVAL_MS);
    }
}
