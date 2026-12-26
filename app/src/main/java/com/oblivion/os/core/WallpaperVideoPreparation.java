package com.oblivion.os.core;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.FrameDropEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.Codec;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Offline MP4 export, using Android codecs and a surface-to-surface GLES resize. */
@OptIn(markerClass = UnstableApi.class)
final class WallpaperVideoPreparation {
    private static final long DEADLINE_MS = 90_000;
    private static final AtomicBoolean EXPORT_ACTIVE = new AtomicBoolean();
    private static final long OUTPUT_LIMIT = 24L * 1024 * 1024;

    private WallpaperVideoPreparation() {}

    static final class EncoderFailure extends IOException {
        EncoderFailure(ExportException cause) { super("Wallpaper encoder failed", cause); }
    }

    static void prepare(Context context, File source, File output, int outputHeight,
                        int bitrate, WallpaperMedia.ImportObserver observer) throws IOException {
        if (observer.isCancelled()) throw new IOException("Wallpaper preparation cancelled");
        if (!EXPORT_ACTIVE.compareAndSet(false, true)) throw new IOException("A previous codec export is still stopping");
        HandlerThread thread = new HandlerThread("wallpaper-codecs", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        CountDownLatch finished = new CountDownLatch(1);
        long deadline = SystemClock.elapsedRealtime() + DEADLINE_MS;
        ActivityManager manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        final class Export implements Runnable {
            Transformer transformer;
            volatile IOException failure;
            boolean done;
            int lastPercent = -1;

            void finish(IOException error, boolean cancel) {
                if (done) return;
                done = true;
                failure = error;
                try {
                    if (cancel && transformer != null) transformer.cancel();
                } catch (RuntimeException e) {
                    if (failure == null) failure = new IOException("Codec cleanup failed", e);
                } finally {
                    if (failure != null) output.delete();
                    EXPORT_ACTIVE.set(false);
                    handler.removeCallbacksAndMessages(null);
                    thread.quitSafely();
                    finished.countDown();
                }
            }

            @Override public void run() {
                if (done) return;
                try {
                    ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
                    if (manager != null) manager.getMemoryInfo(memory);
                    if (observer.isCancelled() || memory.lowMemory || output.length() > OUTPUT_LIMIT
                            || SystemClock.elapsedRealtime() > deadline) {
                        finish(new IOException("Wallpaper preparation cancelled, timed out or exceeded resource limits"), true);
                        return;
                    }
                    if (transformer == null) {
                        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                                .setRemoveAudio(true)
                                .setEffects(new Effects(Collections.emptyList(), Arrays.asList(
                                        Presentation.createForHeight(outputHeight),
                                        FrameDropEffect.createDefaultFrameDropEffect(WallpaperVideoPolicy.MAX_FPS))))
                                .build();
                        Composition composition = new Composition.Builder(new EditedMediaItemSequence.Builder(item).build())
                                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                                .build();
                        VideoEncoderSettings requested = new VideoEncoderSettings.Builder().setBitrate(bitrate).build();
                        DefaultEncoderFactory factory = new DefaultEncoderFactory.Builder(context)
                                .setRequestedVideoEncoderSettings(requested).build();
                        // Observe the delegate's selected configuration; do not replace its
                        // encoder choice, fallbacks, VBR settings, or output format.
                        Codec.EncoderFactory observed = new Codec.EncoderFactory() {
                            @Override public Codec createForAudioEncoding(Format format) throws ExportException {
                                return factory.createForAudioEncoding(format);
                            }
                            @Override public Codec createForVideoEncoding(Format format) throws ExportException {
                                Codec codec = factory.createForVideoEncoding(format);
                                Format selected = codec.getConfigurationFormat();
                                WallpaperTrace.event(context, "compatibility encoder config",
                                        "requestedBps=" + bitrate + " configuredBps=" + selected.averageBitrate
                                                + " requestedMode=" + requested.bitrateMode + " size=" + selected.width
                                                + "x" + selected.height + " configuredFps=" + selected.frameRate);
                                return codec;
                            }
                            @Override public boolean audioNeedsEncoding() { return factory.audioNeedsEncoding(); }
                            @Override public boolean videoNeedsEncoding() { return factory.videoNeedsEncoding(); }
                        };
                        transformer = new Transformer.Builder(context)
                                .setLooper(thread.getLooper())
                                .setVideoMimeType(MimeTypes.VIDEO_H264)
                                .setMaxDelayBetweenMuxerSamplesMs(15_000)
                                .setEncoderFactory(observed)
                                .addListener(new Transformer.Listener() {
                                    @Override public void onCompleted(Composition ignored, ExportResult result) {
                                        WallpaperTrace.event(context, "compatibility export", "frames=" + result.videoFrameCount
                                                + " bytes=" + output.length() + " durationMs=" + result.durationMs
                                                + " encoder=" + result.videoEncoderName + " muxedAverageBps=" + result.averageVideoBitrate);
                                        finish(result.videoFrameCount >= 2 && output.length() > 0 && output.length() <= OUTPUT_LIMIT
                                                ? null : new IOException("Incomplete wallpaper export"), false);
                                    }

                                    @Override public void onError(Composition ignored, ExportResult result, ExportException error) {
                                        WallpaperTrace.event(context, "compatibility export failed", error.getErrorCodeName());
                                        finish(error.errorCode == ExportException.ERROR_CODE_ENCODER_INIT_FAILED
                                                || error.errorCode == ExportException.ERROR_CODE_ENCODING_FAILED
                                                ? new EncoderFailure(error)
                                                : new IOException("Device codec could not prepare this wallpaper", error), false);
                                    }
                                }).build();
                        transformer.start(composition, output.getAbsolutePath());
                    } else {
                        ProgressHolder progress = new ProgressHolder();
                        if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE
                                && progress.progress != lastPercent) {
                            lastPercent = progress.progress;
                            observer.onProgress(lastPercent);
                        }
                    }
                    if (!done) handler.postDelayed(this, 400);
                } catch (RuntimeException | OutOfMemoryError error) {
                    finish(new IOException("Wallpaper preparation failed", error), true);
                }
            }
        }
        Export export = new Export();
        handler.post(export);
        try {
            if (!finished.await(DEADLINE_MS + 5_000, TimeUnit.MILLISECONDS)) {
                handler.post(() -> export.finish(new IOException("Wallpaper codecs timed out"), true));
                throw new IOException("Wallpaper codecs did not respond in time");
            }
        } catch (InterruptedException e) {
            handler.post(() -> export.finish(new IOException("Wallpaper preparation interrupted"), true));
            Thread.currentThread().interrupt();
            throw new IOException("Wallpaper preparation interrupted", e);
        }
        if (export.failure != null) throw export.failure;
    }
}
