package com.oblivion.os.core;

import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Validate actual output, not just media metadata or a decoder declaration. */
final class WallpaperVideoProbe {
    enum Result { FRAME, DECODER_FAILURE, TIMED_OUT, MEMORY_LIMIT }

    private final CountDownLatch finished = new CountDownLatch(1);
    private MediaPlayer player;
    private SurfaceTexture texture;
    private Surface surface;
    private Result result;

    static Result firstFrame(File file) throws IOException {
        WallpaperVideoProbe probe = new WallpaperVideoProbe();
        HandlerThread worker = new HandlerThread("wallpaper-video-probe");
        worker.start();
        Handler handler = new Handler(worker.getLooper());
        handler.post(() -> probe.start(file, handler));
        try {
            return probe.finished.await(8, TimeUnit.SECONDS) ? probe.result : Result.TIMED_OUT;
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Wallpaper video check cancelled");
        }
        finally {
            handler.post(() -> {
                probe.finish(Result.TIMED_OUT);
                worker.quitSafely();
            });
        }
    }

    private void start(File file, Handler handler) {
        try (FileInputStream input = new FileInputStream(file)) {
            // A detached consumer is sufficient: this test waits for one frame and never reads pixels.
            texture = new SurfaceTexture(false);
            texture.setOnFrameAvailableListener(ignored -> finish(Result.FRAME), handler);
            surface = new Surface(texture);
            player = new MediaPlayer();
            player.setDataSource(input.getFD());
            player.setSurface(surface);
            player.setOnErrorListener((p, what, extra) -> {
                Log.w("OBLIVION-Wallpaper", "Import first-frame decoder error " + what + "/" + extra);
                handler.post(() -> finish(Result.DECODER_FAILURE));
                return true;
            });
            player.setOnPreparedListener(p -> {
                if (result != null) return;
                try {
                    p.setVolume(0f, 0f);
                    p.start();
                }
                catch (RuntimeException e) {
                    Log.w("OBLIVION-Wallpaper", "Import first-frame playback could not start", e);
                    finish(Result.DECODER_FAILURE);
                }
            });
            player.prepareAsync();
        }
        catch (IOException | RuntimeException e) {
            Log.w("OBLIVION-Wallpaper", "Import first-frame probe could not prepare the video", e);
            finish(Result.DECODER_FAILURE);
        }
        catch (OutOfMemoryError e) { finish(Result.MEMORY_LIMIT); }
    }

    private void finish(Result result) {
        if (this.result != null) return;
        this.result = result;
        try {
            if (player != null) player.release();
        }
        finally {
            if (surface != null) surface.release();
            if (texture != null) texture.release();
            finished.countDown();
        }
    }
}
