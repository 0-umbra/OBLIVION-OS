import android.graphics.ImageFormat;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Standalone test for a disposable Android host; not compiled into the app. */
public final class WallpaperCodecProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: <local AVC clip> <decoder name>");
        boolean linear = run(args[0], args[1], false);
        boolean surface = run(args[0], args[1], true);
        System.out.println("RESULT linear=" + linear + " surface=" + surface);
        if (!linear || !surface) System.exit(1);
    }

    private static boolean run(String file, String name, boolean surfaceOutput) throws Exception {
        String mode = surfaceOutput ? "graphic" : "linear";
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        ImageReader reader = null;
        HandlerThread worker = null;
        int decoded = 0, readable = 0;
        AtomicInteger acquired = new AtomicInteger();
        AtomicLong lastImageTimestamp = new AtomicLong(Long.MIN_VALUE);
        try {
            extractor.setDataSource(file);
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                if ("video/avc".equals(candidate.getString(MediaFormat.KEY_MIME))) {
                    extractor.selectTrack(i);
                    format = candidate;
                    break;
                }
            }
            if (format == null) throw new IllegalArgumentException("Use an AVC fixture");
            codec = MediaCodec.createByCodecName(name);
            if (surfaceOutput) {
                reader = ImageReader.newInstance(format.getInteger(MediaFormat.KEY_WIDTH),
                        format.getInteger(MediaFormat.KEY_HEIGHT), ImageFormat.PRIVATE, 3);
                worker = new HandlerThread("probe-image-consumer");
                worker.start();
                reader.setOnImageAvailableListener(source -> {
                    try (Image frame = source.acquireNextImage()) {
                        if (frame != null && lastImageTimestamp.getAndSet(frame.getTimestamp()) != frame.getTimestamp()) {
                            acquired.incrementAndGet();
                        }
                    } catch (IllegalStateException ignored) { } // Reader closed during shutdown.
                }, new Handler(worker.getLooper()));
            } else {
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            }
            codec.configure(format, reader == null ? null : reader.getSurface(), null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputEnded = false, outputEnded = false;
            long deadline = SystemClock.elapsedRealtime() + 7000;
            long lastPts = Long.MIN_VALUE;
            while (SystemClock.elapsedRealtime() < deadline && (surfaceOutput ? acquired.get() < 4 : readable < 4)) {
                if (!inputEnded) {
                    int in = codec.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        ByteBuffer data = codec.getInputBuffer(in);
                        if (data == null) throw new IllegalStateException("No input buffer");
                        data.clear();
                        int size = extractor.readSampleData(data, 0);
                        if (size < 0) {
                            inputEnded = true;
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        } else {
                            codec.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                if (!outputEnded) {
                    int out = codec.dequeueOutputBuffer(info, 5000);
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) System.out.println(mode + " " + codec.getOutputFormat());
                    if (out >= 0) {
                        outputEnded = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        boolean render = surfaceOutput && !outputEnded
                                && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0;
                        boolean frame = (info.size > 0 || render) && lastPts != info.presentationTimeUs;
                        if (frame) {
                            decoded++;
                            lastPts = info.presentationTimeUs;
                            if (!surfaceOutput) {
                                ByteBuffer pixels = codec.getOutputBuffer(out);
                                if (pixels != null && pixels.hasRemaining()) readable++;
                            }
                        }
                        codec.releaseOutputBuffer(out, render);
                    }
                } else if (surfaceOutput) {
                    Thread.sleep(10); // Let already queued buffers reach the consumer.
                } else break;
            }
        } catch (MediaCodec.CodecException e) {
            System.out.println(mode + " codec=" + name + " error=" + e.getDiagnosticInfo());
        } catch (RuntimeException e) {
            System.out.println(mode + " error=" + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            try { if (codec != null) codec.release(); }
            finally {
                extractor.release();
                if (reader != null) reader.close();
                if (worker != null) worker.quitSafely();
            }
        }
        System.out.println(mode + " codec=" + name + " decoded=" + decoded + " readable=" + readable + " acquired=" + acquired.get());
        return surfaceOutput ? acquired.get() >= 4 : readable >= 4;
    }
}
