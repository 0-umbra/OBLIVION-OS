package com.oblivion.os.widget;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.oblivion.os.core.ImageUtils;
import com.oblivion.os.core.WineThemeManager;

/**
 * Live wallpaper backdrop for the OBLIVION OS home screen.
 *
 * Shows the packaged default wallpaper with a slow, subtle drift so the home
 * surface feels alive while staying cheap to draw. Memory handling is
 * deliberately conservative:
 * <ul>
 *   <li>the asset is bounds-checked and downsampled before decode (never more
 *       than {@link #MAX_BITMAP_DIMENSION}px on the long side), and one shared
 *       bitmap slot is reused across instances;</li>
 *   <li>low-RAM devices skip the decode entirely;</li>
 *   <li>on {@link ComponentCallbacks2#TRIM_MEMORY_RUNNING_LOW} and above the
 *       animation stops and the current frame is kept (static fallback);</li>
 *   <li>on {@link ComponentCallbacks2#TRIM_MEMORY_BACKGROUND} and above the
 *       bitmap is recycled and the view draws a plain reference-void wash
 *       until the next foreground decode succeeds;</li>
 *   <li>frames are capped around 25 fps and stop whenever the view is not
 *       shown;</li>
 *   <li>after the frame is blitted, a cheap constant dim plus a pre-built
 *       top gradient seat the floating UI (no per-frame allocations, no blur).</li>
 * </ul>
 */
public class WallpaperView extends View {
    private static final String DEFAULT_WALLPAPER_ASSET =
        "wallpapers/" + WineThemeManager.DEFAULT_WALLPAPER_ID + "/image.png";
    private static final int MAX_BITMAP_DIMENSION = 1600;
    private static final float OVERSCAN = 1.10f;        // zoom headroom for the drift
    private static final long DRIFT_PERIOD_MS = 60000L; // full there-and-back cycle
    private static final long FRAME_INTERVAL_MS = 40L;  // frame cap (~25 fps)
    private static final int FALLBACK_COLOR = Color.rgb(14, 13, 20); // reference void #0E0D14
    // Reference wallpaper treatment: a light overall seat so panels read, plus
    // a top scrim behind the status bar / floating toolbar.
    private static final int WALLPAPER_DIM = 0x24000000;  // 14% black
    private static final int TOP_SCRIM_START = 0x73000000; // 45% black
    private static final int TOP_SCRIM_END = 0x00000000;
    private static final float TOP_SCRIM_HEIGHT_DP = 132f;

    private static final Object DECODE_LOCK = new Object();
    private static final java.util.concurrent.ExecutorService DECODE_EXECUTOR =
        java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile Bitmap cachedBitmap; // one shared, bounded frame
    private static boolean decodeAttempted;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint topScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix drawMatrix = new Matrix();
    private boolean staticMode; // true while animation is suspended
    private long driftStartUptime;
    private float topScrimHeight;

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
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                decodeAttempted = false; // allow a fresh decode on return
            }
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
        requestBitmap();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        getContext().getApplicationContext().unregisterComponentCallbacks(componentCallbacks);
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            // Returning to the foreground: resume the live treatment.
            staticMode = false;
            driftStartUptime = SystemClock.uptimeMillis();
            Bitmap bitmap = cachedBitmap;
            if (bitmap == null || bitmap.isRecycled()) {
                synchronized (DECODE_LOCK) { decodeAttempted = false; }
                requestBitmap();
            }
            invalidate();
        }
    }

    private void requestBitmap() {
        synchronized (DECODE_LOCK) {
            if (decodeAttempted || cachedBitmap != null) return;
            decodeAttempted = true;
        }

        final Context appContext = getContext().getApplicationContext();
        DECODE_EXECUTOR.execute(() -> {
            Bitmap decoded = null;
            try {
                if (!isLowRamDevice(appContext)) decoded = decodeWallpaper(appContext);
            }
            catch (OutOfMemoryError ignored) {
                decoded = null; // static fallback
            }

            synchronized (DECODE_LOCK) {
                if (decoded == null) return;
                Bitmap previous = cachedBitmap;
                if (previous == null) cachedBitmap = decoded;
                else if (previous != decoded && !decoded.isRecycled()) decoded.recycle();
            }
            postInvalidate();
        });
    }

    private static boolean isLowRamDevice(Context context) {
        ActivityManager activityManager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        return activityManager != null && activityManager.isLowRamDevice();
    }

    private static Bitmap decodeWallpaper(Context context) {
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

    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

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
        }

        drawMatrix.reset();
        drawMatrix.setScale(scale, scale);
        drawMatrix.postTranslate(dx, dy);
        canvas.drawBitmap(bitmap, drawMatrix, bitmapPaint);

        // Reference integration: seat the floating surfaces, then scrim the
        // status-bar / toolbar band for legible white chrome. Both draws are
        // allocation-free steady state.
        canvas.drawColor(WALLPAPER_DIM);
        if (topScrimHeight > 0f) canvas.drawRect(0f, 0f, width, topScrimHeight, topScrimPaint);

        if (animate) postInvalidateDelayed(FRAME_INTERVAL_MS);
    }
}
