package com.oblivion.os.widget;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.preference.PreferenceManager;

import com.oblivion.os.R;
import com.oblivion.os.core.HomeWallpaperStore;
import com.oblivion.os.core.WallpaperMedia;
import com.oblivion.os.core.diagnostics.DiagnosticLog;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.Future;

/** One poster and at most one muted decoder. Textures and published bitmaps are never recycled while drawn. */
public class WallpaperView extends FrameLayout implements TextureView.SurfaceTextureListener, ComponentCallbacks2 {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView poster;
    private final View dim;
    private final boolean lowRam;
    private TextureView video;
    private MediaPlayer player;
    private Surface surface;
    private Uri source;
    private int type;
    private boolean playbackAllowed;
    private boolean staticFallback;
    private boolean posterReady;
    private boolean videoReady;
    private boolean sourceFailed;
    private boolean registered;
    private int loadGeneration;
    private int videoGeneration;
    private Future<?> posterLoad;
    private Future<?> videoLoad;

    public WallpaperView(Context context, AttributeSet attrs) {
        super(context, attrs);
        app = context.getApplicationContext();
        lowRam = WallpaperMedia.isLowRam(context);
        setBackgroundResource(R.drawable.wallpaper_fallback);
        poster = new ImageView(context);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(poster, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        dim = new View(context);
        addView(dim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setDimPercent(HomeWallpaperStore.DEFAULT_DIM);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    public void refreshFromPrefs() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
        String uri = prefs.getString(HomeWallpaperStore.KEY_URI, "");
        setSource(uri.isEmpty() ? null : Uri.parse(uri), prefs.getInt(HomeWallpaperStore.KEY_TYPE, HomeWallpaperStore.TYPE_DEFAULT));
        setDimPercent(prefs.getInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.DEFAULT_DIM));
    }

    public void setSource(Uri uri, int type) {
        int normalized = uri != null && (type == HomeWallpaperStore.TYPE_IMAGE || type == HomeWallpaperStore.TYPE_VIDEO)
                ? type : HomeWallpaperStore.TYPE_DEFAULT;
        Uri next = normalized == HomeWallpaperStore.TYPE_DEFAULT ? null : uri;
        if (Objects.equals(source, next) && this.type == normalized) return;
        source = next;
        this.type = normalized;
        sourceFailed = false;
        stopVideo();
        clearPoster();
        updateVisibility();
    }

    public void setDimPercent(int percent) {
        dim.setBackgroundColor((HomeWallpaperStore.clampDim(percent) * 255 / 100) << 24);
    }

    public void setPlaybackAllowed(boolean allowed) {
        if (allowed == playbackAllowed) return;
        playbackAllowed = allowed;
        updateVisibility();
    }

    private boolean visible() {
        return registered && getWindowVisibility() == VISIBLE && isShown();
    }

    private boolean canPlay() {
        return type == HomeWallpaperStore.TYPE_VIDEO && source != null && playbackAllowed && visible() &&
                hasWindowFocus() && !lowRam && !staticFallback && videoReady && !sourceFailed;
    }

    private void updateVisibility() {
        if (!visible()) {
            stopVideo();
            if (registered) clearPoster();
            return;
        }
        if (!posterReady && posterLoad == null) requestPoster();
        if (!canPlay()) stopVideo();
        else if (video == null) {
            video = new TextureView(getContext());
            video.setSurfaceTextureListener(this);
            video.setAlpha(0f); // Show the poster until a real video frame arrives.
            addView(video, 1, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
    }

    private void requestPoster() {
        final int request = ++loadGeneration;
        final Uri uri = source;
        final int sourceType = type;
        final int maxEdge = lowRam || staticFallback ? 640 : WallpaperMedia.MAX_IMAGE_EDGE;
        final boolean decodeVideo = !lowRam && !staticFallback;
        posterLoad = WallpaperMedia.IO.submit(() -> {
            android.graphics.Bitmap image = null;
            boolean playable = false;
            try {
                if (sourceType == HomeWallpaperStore.TYPE_VIDEO && decodeVideo) {
                    image = WallpaperMedia.decodeVideoPoster(app, uri, 720);
                    playable = true;
                }
                else image = WallpaperMedia.decodeImage(app, sourceType == HomeWallpaperStore.TYPE_IMAGE ? uri : null, maxEdge);
            }
            catch (IOException | RuntimeException | OutOfMemoryError failure) {
                DiagnosticLog.event(app, "WALLPAPER", "Media could not be decoded; showing a static background");
                if (uri != null) {
                    try { image = WallpaperMedia.decodeImage(app, null, 640); }
                    catch (IOException | RuntimeException | OutOfMemoryError ignored) { /* Gradient fallback. */ }
                }
            }
            final android.graphics.Bitmap bitmap = image;
            final boolean ready = playable;
            main.post(() -> {
                if (request != loadGeneration || !visible()) {
                    if (bitmap != null) bitmap.recycle(); // Never handed to an ImageView.
                    return;
                }
                posterLoad = null;
                posterReady = true;
                videoReady = ready;
                poster.setImageBitmap(bitmap);
                updateVisibility();
            });
        });
    }

    private void clearPoster() {
        loadGeneration++;
        if (posterLoad != null) posterLoad.cancel(true);
        posterLoad = null;
        if (posterReady) poster.setImageDrawable(null);
        posterReady = false;
        videoReady = false;
    }

    private void prepareVideo(SurfaceTexture texture) {
        if (!canPlay() || player != null || videoLoad != null) return;
        final Uri uri = source;
        final int request = ++videoGeneration;
        videoLoad = WallpaperMedia.IO.submit(() -> {
            MediaPlayer incoming = null;
            try {
                incoming = new MediaPlayer();
                incoming.setDataSource(app, uri);
            }
            catch (IOException | RuntimeException | OutOfMemoryError failure) {
                if (incoming != null) incoming.release();
                main.post(() -> { if (request == videoGeneration) onVideoError(); });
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
                surface = new Surface(texture);
                try {
                    loaded.setSurface(surface);
                    loaded.setOnErrorListener((p, what, extra) -> {
                        if (player == p) onVideoError();
                        return true;
                    });
                    loaded.setOnVideoSizeChangedListener((p, width, height) -> {
                        if (player == p) scaleVideo(width, height);
                    });
                    loaded.setOnInfoListener((p, what, extra) -> {
                        if (player == p && video != null && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) video.setAlpha(1f);
                        return false;
                    });
                    loaded.setOnPreparedListener(p -> {
                        if (player != p || !canPlay()) return;
                        p.setLooping(true);
                        p.setVolume(0f, 0f);
                        scaleVideo(p.getVideoWidth(), p.getVideoHeight());
                        p.start();
                    });
                    loaded.prepareAsync();
                }
                catch (IllegalStateException e) { onVideoError(); }
            });
        });
    }

    private void scaleVideo(int width, int height) {
        if (video == null || width <= 0 || height <= 0 || video.getWidth() == 0 || video.getHeight() == 0) return;
        float viewRatio = (float)video.getWidth() / video.getHeight();
        float imageRatio = (float)width / height;
        Matrix crop = new Matrix();
        crop.setScale(Math.max(1f, imageRatio / viewRatio), Math.max(1f, viewRatio / imageRatio),
                video.getWidth() * .5f, video.getHeight() * .5f);
        video.setTransform(crop);
    }

    private void onVideoError() {
        DiagnosticLog.event(app, "WALLPAPER", "Video playback failed; retaining the static poster");
        sourceFailed = true;
        stopVideo();
    }

    private void releaseDecoder() {
        videoGeneration++;
        if (videoLoad != null) videoLoad.cancel(true);
        videoLoad = null;
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            old.release();
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    private void stopVideo() {
        if (video == null) return;
        releaseDecoder();
        TextureView old = video;
        video = null;
        removeView(old);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) { prepareVideo(surface); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        if (player != null) scaleVideo(player.getVideoWidth(), player.getVideoHeight());
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { releaseDecoder(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        registered = true;
        app.registerComponentCallbacks(this);
        updateVisibility();
    }
    @Override protected void onDetachedFromWindow() {
        registered = false;
        app.unregisterComponentCallbacks(this);
        stopVideo();
        clearPoster();
        super.onDetachedFromWindow();
    }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); updateVisibility(); }
    @Override public void onVisibilityAggregated(boolean visible) { super.onVisibilityAggregated(visible); updateVisibility(); }
    @Override public void onWindowFocusChanged(boolean hasFocus) { super.onWindowFocusChanged(hasFocus); updateVisibility(); }
    @Override public void onConfigurationChanged(Configuration config) { super.onConfigurationChanged(config); }
    @Override public void onLowMemory() { onTrimMemory(TRIM_MEMORY_RUNNING_CRITICAL); }
    @Override public void onTrimMemory(int level) {
        if (level == TRIM_MEMORY_UI_HIDDEN || level < TRIM_MEMORY_RUNNING_LOW) return;
        // For this view's remaining lifetime, retain the current poster (or gradient), not a decoder.
        staticFallback = true;
        stopVideo();
        if (!visible()) clearPoster();
    }
}
