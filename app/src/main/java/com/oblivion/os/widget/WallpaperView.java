package com.oblivion.os.widget;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.Matrix;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.preference.PreferenceManager;

import com.oblivion.os.R;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.HomeWallpaperStore;
import com.oblivion.os.core.WallpaperBlur;
import com.oblivion.os.core.WallpaperMedia;
import com.oblivion.os.core.WallpaperMemoryRecovery;
import com.oblivion.os.core.WallpaperSizing;
import com.oblivion.os.core.WallpaperTrace;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.Future;

/** One bounded poster and, while the foreground host permits motion, one muted Surface decoder. */
public class WallpaperView extends FrameLayout implements TextureView.SurfaceTextureListener, ComponentCallbacks2 {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView poster;
    private final View dim;
    private final boolean lowRam;
    private final LruCache<Integer, Bitmap> blurCache = new LruCache<>(3);
    private static final WallpaperMemoryRecovery MEMORY = new WallpaperMemoryRecovery();
    private static final long FRAME_TIMEOUT_MS = 8_000;
    private final Runnable frameWatchdog = this::checkFrameDeadline;
    private long lastFrameTimestamp = Long.MIN_VALUE;
    private long lastFrameAt;
    private long firstFrameAt;
    private long maxFrameGapMs;
    private int framesLatched;
    private boolean sampledInterval;
    private String playbackRole = "preview";
    private final Runnable buildBlur = this::requestBlur;
    private TextureView video;
    private final Matrix videoCrop = new Matrix();
    private String lastVideoGeometry;
    private MediaPlayer player;
    private Surface surface;
    private SurfaceTexture decoderTexture;
    private Uri source;
    private Bitmap sharp;
    private int type;
    private int blur;
    private int dimPercent;
    private int imageLimit = WallpaperMedia.MAX_IMAGE_EDGE;
    private boolean playbackAllowed;
    private boolean playbackInterval;
    private final Runnable recoverMemory = this::checkMemory;
    private boolean memoryCheckPending;
    private long memoryPollMs = WallpaperMemoryRecovery.SAMPLE_INTERVAL_MS;
    private boolean memoryPosterNotified;
    private boolean posterLoaded;
    private boolean hostActive = true;
    private int stallRetries;
    private boolean videoFailed;
    private boolean videoShown;
    private boolean videoStarted;
    private boolean registered;
    private int loadGeneration;
    private int videoGeneration;
    private int blurGeneration;
    private Future<?> posterLoad;
    private Future<?> videoLoad;
    private Future<?> blurLoad;
    private Callback<Boolean> videoPreviewResult;
    private Callback<Integer> posterFallbackListener;

    public WallpaperView(Context context, AttributeSet attrs) {
        super(context, attrs);
        app = context.getApplicationContext();
        lowRam = WallpaperMedia.isLowRam(context);
        setBackgroundResource(R.drawable.premium_desktop_canvas);
        poster = new ImageView(context);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(poster, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        dim = new View(context);
        addView(dim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setDimPercent(HomeWallpaperStore.DEFAULT_DIM);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    public void refreshFromPrefs() {
        playbackRole = "home";
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
        String uri = prefs.getString(HomeWallpaperStore.KEY_URI, "");
        setBlurPercent(prefs.getInt(HomeWallpaperStore.KEY_BLUR, HomeWallpaperStore.DEFAULT_BLUR));
        setDimPercent(prefs.getInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.DEFAULT_DIM));
        setSource(uri.isEmpty() ? null : Uri.parse(uri), prefs.getInt(HomeWallpaperStore.KEY_TYPE, HomeWallpaperStore.TYPE_DEFAULT));
    }

    public void setSource(Uri uri, int type) {
        int normalized = uri != null && (type == HomeWallpaperStore.TYPE_IMAGE || type == HomeWallpaperStore.TYPE_VIDEO)
                ? type : HomeWallpaperStore.TYPE_DEFAULT;
        Uri next = normalized == HomeWallpaperStore.TYPE_DEFAULT ? null : uri;
        if (Objects.equals(source, next) && this.type == normalized) return;
        source = next;
        this.type = normalized;
        videoFailed = false;
        stallRetries = 0;
        stopVideo();
        clearPoster();
        updateVisibility();
    }

    public void setDimPercent(int percent) {
        dimPercent = HomeWallpaperStore.clampDim(percent);
        dim.setBackgroundColor((dimPercent * 255 / 100) << 24);
    }

    public void setBlurPercent(int percent) {
        int next = HomeWallpaperStore.clampBlur(percent);
        if (blur == next) return;
        blur = next;
        if (source == null && blur == 0) clearPoster();
        updateVisibility();
        updateVideoLayer();
        showPosterForBlur();
    }

    public void setImageLimit(int edge) { imageLimit = edge; }

    public void setPosterFallbackListener(Callback<Integer> callback) { posterFallbackListener = callback; }

    public void setVideoPreviewResult(Callback<Boolean> callback) { videoPreviewResult = callback; }

    public void setPlaybackAllowed(boolean allowed) {
        if (allowed == playbackAllowed) return;
        playbackAllowed = allowed;
        if (type == HomeWallpaperStore.TYPE_VIDEO) trace("destination", "allowsPlayback=" + allowed);
        updateVisibility();
    }

    public void setHostActive(boolean active) {
        if (hostActive == active) return;
        hostActive = active;
        if (type == HomeWallpaperStore.TYPE_VIDEO) trace("lifecycle", "hostActive=" + active);
        updateVisibility();
    }

    public boolean supportsLiveBlur() {
        return Build.VERSION.SDK_INT >= 31 && isHardwareAccelerated();
    }

    /** Bound the blur layer, not the source or decoder. At 0% use the full view with no effect. */
    private void updateVideoLayer() {
        if (video == null) return;
        boolean effect = supportsLiveBlur() && blur > 0;
        int width = getWidth(), height = getHeight();
        LayoutParams params = (LayoutParams)video.getLayoutParams();
        if (width > 0 && height > 0 && params != null) {
            int[] layer = WallpaperSizing.videoLayer(width, height, lowRam, effect);
            if (params.width != layer[0] || params.height != layer[1]) {
                video.setLayoutParams(new LayoutParams(layer[0], layer[1], Gravity.CENTER));
                trace("layer resize", "viewport=" + width + "x" + height + " layer=" + layer[0] + "x" + layer[1] + " blur=" + blur);
            }
            video.setScaleX((float)width / layer[0]);
            video.setScaleY((float)height / layer[1]);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            float radius = (1f + blur * .28f) / Math.max(video.getScaleX(), video.getScaleY());
            video.setRenderEffect(effect ? RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) : null);
        }
    }

    private boolean visible() { return hostActive && registered && getWindowVisibility() == VISIBLE && isShown(); }

    private boolean canPlay() {
        return type == HomeWallpaperStore.TYPE_VIDEO && source != null && playbackAllowed && visible()
                && !MEMORY.isBlocked() && !videoFailed;
    }

    private void updateVisibility() {
        boolean visible = visible();
        boolean active = visible && playbackAllowed;
        if (active != playbackInterval) {
            playbackInterval = active;
            if (active) retryPlayback();
        }
        if (!active || type != HomeWallpaperStore.TYPE_VIDEO || source == null) cancelMemoryCheck();
        else if (MEMORY.isBlocked()) {
            scheduleMemoryCheck(MEMORY.delayBeforeSample(SystemClock.uptimeMillis()));
            if (!memoryPosterNotified) {
                memoryPosterNotified = true;
                if (posterFallbackListener != null) posterFallbackListener.call(R.string.wallpaper_video_memory_paused);
            }
        }
        if (!visible) {
            stopVideo();
            if (registered) clearPoster();
            return;
        }
        if (!videoShown && !posterLoaded && posterLoad == null && getWidth() > 0 && getHeight() > 0
                && (source != null || blur > HomeWallpaperStore.DEFAULT_BLUR)) requestPoster();
        if (!canPlay()) stopVideo();
        else if (video == null) {
            video = new TextureView(getContext());
            video.setSurfaceTextureListener(this);
            // A transparent TextureView can composite its first buffer above the poster,
            // even on renderers that skip updating fully occluded layers.
            video.setOpaque(false);
            addView(video, 1, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
            updateVideoLayer();
        } else if (decoderTexture == null && video.isAvailable()) {
            prepareVideo(video.getSurfaceTexture());
        }
    }

    private void requestPoster() {
        final int request = ++loadGeneration;
        final Uri uri = source;
        final int sourceType = type;
        final int width = getWidth(), height = getHeight();
        final int maxEdge = lowRam || MEMORY.isBlocked() ? Math.min(imageLimit, 640) : imageLimit;
        // Rasterize the small themed vector only when default artwork needs the blur pipeline.
        final Drawable defaultArt = uri == null ? getContext().getDrawable(R.drawable.premium_desktop_canvas) : null;
        posterLoad = WallpaperMedia.IO.submit(() -> {
            Bitmap image = null;
            int failureMessage = 0;
            try {
                if (defaultArt != null) {
                    float scale = Math.min(1f, 640f / Math.max(width, height));
                    int w = Math.max(1, Math.round(width * scale));
                    int h = Math.max(1, Math.round(height * scale));
                    image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    defaultArt.setBounds(0, 0, w, h);
                    defaultArt.draw(new Canvas(image));
                } else {
                    image = sourceType == HomeWallpaperStore.TYPE_VIDEO ? WallpaperMedia.decodeVideoPoster(app, uri, Math.min(maxEdge, 720))
                            : WallpaperMedia.decodeImage(app, uri, maxEdge, width, height);
                }
            }
            catch (IOException | RuntimeException | OutOfMemoryError failure) {
                failureMessage = WallpaperMedia.reportFailure(app, "Reading wallpaper; using default artwork", failure);
                if (uri != null) {
                    try { image = WallpaperMedia.decodeImage(app, null, 640); }
                    catch (IOException | RuntimeException | OutOfMemoryError ignored) { /* Keep the gradient. */ }
                }
            }
            final Bitmap bitmap = image;
            final int reason = failureMessage;
            main.post(() -> {
                if (request != loadGeneration || !visible()) {
                    if (bitmap != null) bitmap.recycle(); // This worker never published it.
                    return;
                }
                posterLoad = null;
                posterLoaded = true;
                sharp = bitmap;
                poster.setImageBitmap(sharp);
                showPosterForBlur();
                if (reason != 0 && posterFallbackListener != null) posterFallbackListener.call(reason);
                updateVisibility();
            });
        });
    }

    private void showPosterForBlur() {
        cancelBlur();
        if (!visible() || sharp == null) return;
        if (blur == HomeWallpaperStore.DEFAULT_BLUR) poster.setImageBitmap(sharp);
        else {
            Bitmap cached = blurCache.get(blur);
            if (cached != null) poster.setImageBitmap(cached);
            else main.postDelayed(buildBlur, 36); // Coalesce rapid slider moves.
        }
    }

    private void requestBlur() {
        final Bitmap original = sharp;
        if (!visible() || original == null || blur == 0) return;
        final int request = ++blurGeneration;
        final int strength = blur;
        blurLoad = WallpaperMedia.IO.submit(() -> {
            Bitmap result = null;
            try {
                int[] size = WallpaperSizing.fitInside(original.getWidth(), original.getHeight(), WallpaperBlur.MAX_EDGE);
                Bitmap small = Bitmap.createScaledBitmap(original, size[0], size[1], true);
                int[] pixels = new int[size[0] * size[1]];
                try { small.getPixels(pixels, 0, size[0], 0, 0, size[0], size[1]); }
                finally { if (small != original) small.recycle(); }
                WallpaperBlur.apply(pixels, size[0], size[1], strength);
                result = Bitmap.createBitmap(pixels, size[0], size[1], Bitmap.Config.ARGB_8888);
            }
            catch (RuntimeException | OutOfMemoryError failure) {
                WallpaperMedia.reportFailure(app, "Preparing blur; keeping a static poster", failure);
            }
            final Bitmap bitmap = result;
            main.post(() -> {
                if (request != blurGeneration || !visible()) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                blurLoad = null;
                if (bitmap != null) blurCache.put(strength, bitmap);
                poster.setImageBitmap(bitmap != null ? bitmap : sharp);
            });
        });
    }

    private void cancelBlur() {
        blurGeneration++;
        main.removeCallbacks(buildBlur);
        if (blurLoad != null) blurLoad.cancel(true);
        blurLoad = null;
    }

    private void clearPoster() {
        loadGeneration++;
        if (posterLoad != null) posterLoad.cancel(true);
        posterLoad = null;
        cancelBlur();
        blurCache.evictAll(); // Published bitmaps may still be on the render thread; drop references, not recycle().
        poster.setImageDrawable(null);
        sharp = null;
        posterLoaded = false;
    }

    private void trace(String stage, String details) {
        WallpaperTrace.event(app, playbackRole + " " + stage, details);
    }

    private void prepareVideo(SurfaceTexture texture) {
        if (texture == null || !canPlay() || video == null || video.getSurfaceTexture() != texture || player != null || videoLoad != null) return;
        final Uri uri = source;
        final int request = ++videoGeneration;
        WallpaperTrace.device(app);
        trace("request", "generation=" + request + " " + renderDescription() + " lowRam=" + lowRam + " hardwareCanvas=" + isHardwareAccelerated());
        final String role = playbackRole;
        decoderTexture = texture;
        lastFrameAt = SystemClock.uptimeMillis();
        main.postDelayed(frameWatchdog, FRAME_TIMEOUT_MS);
        videoLoad = WallpaperMedia.PLAYBACK_IO.submit(() -> {
            MediaPlayer incoming = null;
            try {
                if (!WallpaperMedia.inspectPlayback(app, uri, role, lowRam)) {
                    main.post(() -> {
                        if (request != videoGeneration) return;
                        onVideoError("Video dimensions or frame rate exceed the low-RAM budget");
                        if (posterFallbackListener != null) posterFallbackListener.call(R.string.wallpaper_video_low_memory);
                    });
                    return;
                }
                incoming = new MediaPlayer();
                WallpaperMedia.openVideo(app, incoming, uri);
            }
            catch (IOException | RuntimeException | OutOfMemoryError failure) {
                if (incoming != null) incoming.release();
                main.post(() -> { if (request == videoGeneration) onVideoError("Could not open video: " + failure.getClass().getSimpleName()); });
                return;
            }
            final MediaPlayer loaded = incoming;
            main.post(() -> {
                if (request != videoGeneration || !canPlay() || video == null || video.getSurfaceTexture() != texture) {
                    loaded.release();
                    return;
                }
                videoLoad = null;
                player = loaded;
                try {
                    surface = new Surface(texture);
                    trace("attach", "generation=" + request + " valid=" + surface.isValid());
                    if (!surface.isValid()) {
                        // Avoid changing the view hierarchy from a Surface callback.
                        main.post(() -> { if (request == videoGeneration) recoverSurface("Surface invalid at attach"); });
                        return;
                    }
                    loaded.setSurface(surface);
                    loaded.setOnErrorListener((p, what, extra) -> {
                        if (player == p) onVideoError("Decoder error " + what + "/" + extra + " " + WallpaperTrace.playerMetrics(p));
                        return true;
                    });
                    loaded.setOnVideoSizeChangedListener((p, width, height) -> {
                        if (player != p) return;
                        trace("output size", width + "x" + height);
                        scaleVideo(width, height);
                    });
                    loaded.setOnInfoListener((p, what, extra) -> {
                        if (player == p && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
                            trace("decoder first render", WallpaperTrace.playerMetrics(p));
                        return false;
                    });
                    loaded.setOnPreparedListener(p -> {
                        if (player != p || !canPlay()) return;
                        try {
                            p.setLooping(true);
                            p.setVolume(0f, 0f);
                            scaleVideo(p.getVideoWidth(), p.getVideoHeight());
                            p.start();
                            videoStarted = true;
                            trace("prepared", "video=" + p.getVideoWidth() + "x" + p.getVideoHeight());
                        }
                        catch (RuntimeException failure) { onVideoError("Could not start video"); }
                    });
                    loaded.prepareAsync();
                }
                catch (RuntimeException failure) { onVideoError("Could not prepare video surface"); }
            });
        });
    }

    // TextureView exposes its view dimensions, not the producer's negotiated buffer allocation.
    private String renderDescription() {
        return "viewport=" + getWidth() + "x" + getHeight()
                + " textureView=" + (video == null ? "none" : video.getWidth() + "x" + video.getHeight())
                + " decoded=" + (player == null ? "unknown" : player.getVideoWidth() + "x" + player.getVideoHeight())
                + " blur=" + blur + " dim=" + dimPercent
                + " effect=" + (blur == 0 ? "none" : supportsLiveBlur() ? "live-blur" : "unsupported");
    }

    private void scaleVideo(int width, int height) {
        if (video == null || width <= 0 || height <= 0 || video.getWidth() == 0 || video.getHeight() == 0) return;
        int layerWidth = video.getWidth(), layerHeight = video.getHeight();
        double layerFill = WallpaperSizing.fillScale(width, height, layerWidth, layerHeight);
        // TextureView's untransformed coordinates span the entire layer. Set a
        // single centered, uniform crop in source space, with no intermediate
        // application bitmap or RenderEffect when blur is zero.
        videoCrop.setScale((float)(layerFill * width / layerWidth), (float)(layerFill * height / layerHeight),
                layerWidth * .5f, layerHeight * .5f);
        video.setTransform(videoCrop);
        if (getWidth() > 0 && getHeight() > 0) {
            double fill = WallpaperSizing.fillScale(width, height, getWidth(), getHeight());
            String geometry = renderDescription() + String.format(java.util.Locale.ROOT,
                    " fill=%.4f layerFill=%.4f cropSource=%.1fx%.1f sampling=platform-texture",
                    fill, layerFill, layerWidth / layerFill, layerHeight / layerFill);
            if (!geometry.equals(lastVideoGeometry)) {
                trace("geometry", geometry);
                lastVideoGeometry = geometry;
            }
        }
    }

    private void checkFrameDeadline() {
        if (decoderTexture == null || !canPlay()) return;
        long remaining = FRAME_TIMEOUT_MS - (SystemClock.uptimeMillis() - lastFrameAt);
        if (remaining <= 0) recoverSurface("Timed out waiting for advancing video frames; stage="
                + (videoStarted ? "started" : player != null ? "prepare" : "open") + " generation=" + videoGeneration);
        else main.postDelayed(frameWatchdog, remaining);
    }

    private void recoverSurface(String reason) {
        if (stallRetries++ > 0) {
            onVideoError(reason);
            return;
        }
        trace("surface recovery", reason + "; retrying once, latched=" + framesLatched);
        stopVideo();
        updateVisibility();
    }

    private void onVideoError(String reason) {
        trace("fallback", reason + "; keeping the static poster");
        videoFailed = true;
        stopVideo();
        if (videoPreviewResult != null) videoPreviewResult.call(false);
    }

    private void releaseDecoder() {
        videoGeneration++;
        decoderTexture = null;
        lastVideoGeometry = null;
        main.removeCallbacks(frameWatchdog);
        lastFrameTimestamp = Long.MIN_VALUE;
        if (videoLoad != null) videoLoad.cancel(true);
        videoLoad = null;
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            trace("release", "latched=" + framesLatched + " maxGapMs=" + maxFrameGapMs + " " + WallpaperTrace.playerMetrics(old));
            old.release();
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
        videoShown = false;
        videoStarted = false;
        framesLatched = 0;
        maxFrameGapMs = 0;
        sampledInterval = false;
        poster.setVisibility(VISIBLE);
    }

    private void stopVideo() {
        if (video == null) return;
        trace("surface remove", "generation=" + videoGeneration + " available=" + video.isAvailable());
        releaseDecoder();
        TextureView old = video;
        video = null;
        removeView(old);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) { prepareVideo(texture); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        if (player != null && videoStarted) scaleVideo(player.getVideoWidth(), player.getVideoHeight());
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        trace("surface destroyed", "matched=" + (texture == decoderTexture) + " generation=" + videoGeneration);
        if (texture == decoderTexture) {
            releaseDecoder();
        }
        return true;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        if (texture != decoderTexture || !videoStarted || !canPlay()) return;
        long timestamp = texture.getTimestamp();
        if (timestamp == lastFrameTimestamp) return;
        boolean advancing = lastFrameTimestamp != Long.MIN_VALUE;
        long now = SystemClock.uptimeMillis();
        framesLatched++;
        if (!advancing) {
            firstFrameAt = now;
            trace("first texture latch", "timestampNs=" + timestamp + " " + renderDescription());
        } else maxFrameGapMs = Math.max(maxFrameGapMs, now - lastFrameAt);
        lastFrameTimestamp = timestamp;
        lastFrameAt = now;
        if (!sampledInterval && now - firstFrameAt >= 4000) {
            sampledInterval = true;
            trace("four-second sample", "latched=" + framesLatched + " maxGapMs=" + maxFrameGapMs +
                    " timestampNs=" + timestamp + " " + renderDescription() + " " + WallpaperTrace.playerMetrics(player));
        }
        if (advancing && !videoShown) {
            videoShown = true;
            poster.setVisibility(INVISIBLE);
            trace("advancing texture", "timestampNs=" + timestamp + "; poster hidden; generation=" + videoGeneration);
            if (videoPreviewResult != null) videoPreviewResult.call(true);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (type != HomeWallpaperStore.TYPE_VIDEO && (oldw > 0 && oldh > 0)) clearPoster();
        updateVisibility();
        updateVideoLayer();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        registered = true;
        app.registerComponentCallbacks(this);
        updateVisibility();
    }
    @Override protected void onDetachedFromWindow() {
        registered = false;
        playbackInterval = false;
        cancelMemoryCheck();
        app.unregisterComponentCallbacks(this);
        stopVideo();
        clearPoster();
        super.onDetachedFromWindow();
    }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); updateVisibility(); }
    @Override public void onVisibilityAggregated(boolean visible) { super.onVisibilityAggregated(visible); updateVisibility(); }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && playbackAllowed) updateVisibility();
    }

    private void retryPlayback() {
        videoFailed = false;
        stallRetries = 0;
    }

    private void scheduleMemoryCheck(long delay) {
        if (memoryCheckPending) return;
        memoryCheckPending = true;
        main.postDelayed(recoverMemory, delay);
    }

    private void cancelMemoryCheck() {
        main.removeCallbacks(recoverMemory);
        memoryCheckPending = false;
        memoryPollMs = WallpaperMemoryRecovery.SAMPLE_INTERVAL_MS;
        memoryPosterNotified = false;
    }

    private void checkMemory() {
        memoryCheckPending = false;
        if (!visible() || !playbackAllowed || source == null || type != HomeWallpaperStore.TYPE_VIDEO) {
            cancelMemoryCheck();
            return;
        }
        long now = SystemClock.uptimeMillis();
        long quiet = MEMORY.delayBeforeSample(now);
        if (MEMORY.isBlocked() && quiet > 0) {
            scheduleMemoryCheck(quiet);
            return;
        }
        ActivityManager manager = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(memory);
        if (MEMORY.sample(now, memory.lowMemory, memory.availMem, memory.threshold)) {
            trace("trim recovery", "resuming saved source; availableMiB=" + (memory.availMem >> 20));
            cancelMemoryCheck();
            retryPlayback();
            updateVisibility();
        } else {
            trace("trim hold", "pressure=" + memory.lowMemory + " availableMiB=" + (memory.availMem >> 20)
                    + " thresholdMiB=" + (memory.threshold >> 20) + " nextMs=" + memoryPollMs);
            scheduleMemoryCheck(memoryPollMs);
            memoryPollMs = Math.min(memoryPollMs * 2, WallpaperMemoryRecovery.MAX_POLL_MS);
        }
    }
    @Override public void onConfigurationChanged(Configuration config) { super.onConfigurationChanged(config); }
    @Override public void onLowMemory() { onTrimMemory(TRIM_MEMORY_RUNNING_CRITICAL); }
    @Override public void onTrimMemory(int level) {
        // Background/hidden trim does not imply foreground critical pressure.
        if (level < TRIM_MEMORY_RUNNING_LOW || level >= TRIM_MEMORY_UI_HIDDEN) return;
        blurCache.evictAll();
        if (level < TRIM_MEMORY_RUNNING_CRITICAL) return;
        // Receiving this callback can race a window focus or lifecycle change.
        // Record pressure even then, so a reopened Preview cannot bypass the hold.
        MEMORY.critical(SystemClock.uptimeMillis());
        boolean hadVideo = video != null;
        stopVideo();
        if (registered) clearPoster();
        cancelMemoryCheck();
        if (hadVideo) trace("trim", "using still, Android level=" + level);
        updateVisibility();
    }
}
