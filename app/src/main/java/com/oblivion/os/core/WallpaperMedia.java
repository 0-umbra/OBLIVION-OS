package com.oblivion.os.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;

import androidx.preference.PreferenceManager;

import com.oblivion.os.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Launcher media transactions use private files. Guest wallpaper storage stays independent. */
public final class WallpaperMedia {
    public interface ImportObserver {
        boolean isCancelled();
        void onProgress(int percent);
    }
    public static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> new Thread(r, "wallpaper-render-io"));
    public static final ExecutorService PLAYBACK_IO = Executors.newSingleThreadExecutor(r -> new Thread(r, "wallpaper-playback-io"));
    public static final ExecutorService IMPORT = Executors.newSingleThreadExecutor(r -> new Thread(r, "wallpaper-import"));
    public static final int MAX_IMAGE_EDGE = 3840;
    private static final int MAX_IMAGE_PIXELS = 4 * 1024 * 1024;
    private static final long MAX_IMAGE_BYTES = 64L * 1024 * 1024;
    private static final int LOW_MEMORY_IMAGE_EDGE = 800;
    private static final int MAX_VIDEO_POSTER_EDGE = 720;
    private static final long MAX_VIDEO_BYTES = 256L * 1024 * 1024;
    private static final long MAX_DRAFT_AGE = 24L * 60 * 60 * 1000;
    private static final String ASSET_SCHEME = "oblivion-wallpaper";
    private static final String ASSET_PREFIX = "import-";
    private static final Pattern ASSET_NAME = Pattern.compile("import-[0-9]+\\.(image|video)");
    private static final String DEFAULT_ART = "wallpapers/" + WineThemeManager.DEFAULT_WALLPAPER_ID + "/image.png";

    private static final class MediaFailure extends IOException {
        final int message;
        MediaFailure(int message) { this(message, null); }
        MediaFailure(int message, Throwable cause) { super(cause); this.message = message; }
    }

    private WallpaperMedia() {}

    public static boolean isLowRam(Context context) {
        ActivityManager manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        return manager != null && manager.isLowRamDevice();
    }

    private static File directory(Context context) { return new File(context.getFilesDir(), "launcher-wallpapers"); }

    private static File localFile(Context context, Uri uri) {
        if (uri == null || !ASSET_SCHEME.equals(uri.getScheme())) return null;
        String name = uri.getSchemeSpecificPart();
        return name != null && ASSET_NAME.matcher(name).matches() ? new File(directory(context), name) : null;
    }

    private static File posterFile(File video) { return new File(video.getParentFile(), video.getName() + ".poster"); }

    private static File pendingPreviewFile(File video) {
        return new File(video.getParentFile(), video.getName() + ".needs-preview");
    }

    public static boolean needsVideoPreview(Context context, Uri uri) {
        File video = localFile(context, uri);
        return video != null && pendingPreviewFile(video).isFile();
    }

    /** Run on the import worker, and only after the real preview TextureView latches advancing frames. */
    public static boolean confirmVideoPreview(Context context, Uri uri) {
        File video = localFile(context, uri);
        if (video == null || !video.isFile()) return false;
        File marker = pendingPreviewFile(video);
        if (marker.exists() && !marker.delete()) return false;
        WallpaperTrace.event(context, "preview validation", "attached texture advanced; source can be applied");
        return true;
    }

    /** Decode at the requested display size, never at an unrestricted source size. */
    public static Bitmap decodeImage(Context context, Uri uri, int maxEdge) throws IOException {
        return decodeImage(context, uri, maxEdge, 0, 0);
    }

    public static Bitmap decodeImage(Context context, Uri uri, int maxEdge, int width, int height) throws IOException {
        File local = localFile(context, uri);
        ImageInput input = local != null ? () -> new FileInputStream(local)
                : uri == null ? () -> context.getAssets().open(DEFAULT_ART) : () -> openDocument(context, uri);
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.Source source = local != null ? ImageDecoder.createSource(local)
                    : uri == null ? ImageDecoder.createSource(context.getAssets(), DEFAULT_ART)
                    : ImageDecoder.createSource(context.getContentResolver(), uri);
            return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
                int[] size = WallpaperSizing.forViewport(info.getSize().getWidth(), info.getSize().getHeight(),
                        width, height, maxEdge, MAX_IMAGE_PIXELS);
                decoder.setTargetSize(size[0], size[1]);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB));
            });
        }
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream stream = input.open()) {
            orientation = new ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, orientation);
        }
        catch (IOException ignored) { /* Some supported formats have no EXIF. The decoder still validates the source. */ }
        boolean swap = orientation >= ExifInterface.ORIENTATION_TRANSPOSE && orientation <= ExifInterface.ORIENTATION_ROTATE_270;
        Bitmap bitmap = decodeSampledImage(input, maxEdge, swap ? height : width, swap ? width : height);
        Matrix transform = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: transform.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: transform.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: transform.setScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: transform.setRotate(90); transform.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: transform.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: transform.setRotate(90); transform.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: transform.setRotate(270); break;
            default: return bitmap;
        }
        try { return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true); }
        finally { bitmap.recycle(); }
    }

    private interface ImageInput { InputStream open() throws IOException; }

    private static Bitmap decodeSampledImage(ImageInput source, int maxEdge, int width, int height) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = source.open()) { BitmapFactory.decodeStream(input, null, options); }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Image bounds not readable");
        // BitmapFactory only supports power-of-two sampling. Honor the hard memory budget;
        // choose the closest sample that does not undershoot the viewport if memory permits.
        int[] budget = WallpaperSizing.forViewport(options.outWidth, options.outHeight, 0, 0, maxEdge, MAX_IMAGE_PIXELS);
        int[] target = WallpaperSizing.forViewport(options.outWidth, options.outHeight, width, height, maxEdge, MAX_IMAGE_PIXELS);
        int budgetSample = WallpaperSizing.sampleSize(options.outWidth, options.outHeight, Math.max(budget[0], budget[1]));
        int targetSample = WallpaperSizing.sampleSize(options.outWidth, options.outHeight, Math.max(target[0], target[1]));
        options.inSampleSize = Math.max(budgetSample, targetSample / 2);
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB);
        try (InputStream input = source.open()) {
            Bitmap bitmap = BitmapFactory.decodeStream(input, null, options);
            if (bitmap == null) throw new IOException("Image decode failed");
            return bitmap;
        }
    }

    private static InputStream openDocument(Context context, Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new MediaFailure(R.string.wallpaper_read_error);
        InputStream stream;
        try { stream = context.getContentResolver().openInputStream(uri); }
        catch (FileNotFoundException | SecurityException e) { throw new MediaFailure(R.string.wallpaper_read_error, e); }
        if (stream == null) throw new MediaFailure(R.string.wallpaper_read_error);
        return stream;
    }

    /** New videos have one stored poster, so blur, redraw, and resume do not seek the decoder. */
    public static Bitmap decodeVideoPoster(Context context, Uri uri, int maxEdge) throws IOException {
        File local = localFile(context, uri);
        if (local != null) {
            if (local.length() == 0) throw new MediaFailure(R.string.wallpaper_read_error);
            return decodeSampledImage(() -> new FileInputStream(posterFile(local)), maxEdge, 0, 0);
        }
        if (isLowRam(context) && !videoFitsLowRam(context, uri)) return decodeImage(context, null, maxEdge);
        return extractVideoPoster(context, uri, null, maxEdge); // Existing persisted SAF selections.
    }

    private static Bitmap extractVideoPoster(Context context, Uri uri, File file, int maxEdge) throws IOException {
        if (Build.VERSION.SDK_INT < 27) throw new MediaFailure(R.string.wallpaper_video_android_version);
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            if (file != null) {
                try (FileInputStream input = new FileInputStream(file)) { retriever.setDataSource(input.getFD()); }
            } else retriever.setDataSource(context, uri);
            int w = metadataInt(retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            int h = metadataInt(retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            int rotation = metadataInt(retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (w <= 0 || h <= 0) throw new MediaFailure(R.string.wallpaper_video_decode_error);
            int[] size = rotation == 90 || rotation == 270 ? WallpaperSizing.fitInside(h, w, maxEdge)
                    : WallpaperSizing.fitInside(w, h, maxEdge);
            Bitmap frame = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size[0], size[1]);
            if (frame == null) throw new MediaFailure(R.string.wallpaper_video_decode_error);
            return frame;
        }
        catch (IllegalArgumentException | IllegalStateException e) {
            throw new MediaFailure(R.string.wallpaper_video_decode_error, e);
        }
        finally { retriever.release(); }
    }

    private static int metadataInt(MediaMetadataRetriever retriever, int key) {
        String value = retriever.extractMetadata(key);
        return value != null ? Integer.parseInt(value) : 0;
    }

    private static void openLocalVideo(MediaExtractor extractor, File file) throws IOException {
        // Let the media service read a descriptor opened by this app. It may
        // not have permission to traverse the app-private import directory.
        try (FileInputStream input = new FileInputStream(file)) { extractor.setDataSource(input.getFD()); }
    }

    private static MediaFormat readVideoFormat(Context context, Uri uri, File file) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            if (file != null) openLocalVideo(extractor, file);
            else extractor.setDataSource(context, uri, null);
            MediaFormat video = null;
            long durationUs = 0;
            for (int index = 0; index < extractor.getTrackCount(); index++) {
                MediaFormat format = extractor.getTrackFormat(index);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && video == null) video = format;
                if ((mime.startsWith("audio/") || mime.startsWith("video/")) && format.containsKey(MediaFormat.KEY_DURATION)) {
                    durationUs = Math.max(durationUs, format.getLong(MediaFormat.KEY_DURATION));
                }
            }
            if (video != null) {
                // MediaPlayer loops the presentation, including the muted audio track if present.
                if (durationUs > 0) video.setLong(MediaFormat.KEY_DURATION, durationUs);
                return video;
            }
            WallpaperTrace.event(context, "metadata", "no video track; trackCount=" + extractor.getTrackCount());
            throw new MediaFailure(R.string.wallpaper_video_decode_error);
        }
        catch (IOException | RuntimeException failure) {
            WallpaperTrace.event(context, "metadata failed", failure.getClass().getSimpleName());
            throw new MediaFailure(R.string.wallpaper_video_decode_error, failure);
        }
        finally { extractor.release(); }
    }

    private static int formatInt(MediaFormat format, String key, int fallback) {
        return format.containsKey(key) ? format.getInteger(key) : fallback;
    }

    private static float frameRate(MediaFormat format) {
        if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) return 0f;
        try { return format.getFloat(MediaFormat.KEY_FRAME_RATE); }
        catch (ClassCastException e) { return format.getInteger(MediaFormat.KEY_FRAME_RATE); }
    }

    private static boolean fitsLowRam(MediaFormat format) {
        return HomeWallpaperStore.fitsLowRamVideoBudget(formatInt(format, MediaFormat.KEY_WIDTH, 0),
                formatInt(format, MediaFormat.KEY_HEIGHT, 0), frameRate(format));
    }

    private static String videoDescription(MediaFormat format, long bytes) {
        long duration = format.containsKey(MediaFormat.KEY_DURATION) ? format.getLong(MediaFormat.KEY_DURATION) : 0;
        long estimatedBitrate = bytes > 0 && duration > 0 ? bytes * 8_000_000L / duration : -1;
        return "mime=" + format.getString(MediaFormat.KEY_MIME) + " dimensions=" +
                formatInt(format, MediaFormat.KEY_WIDTH, 0) + "x" + formatInt(format, MediaFormat.KEY_HEIGHT, 0) +
                " fps=" + frameRate(format) + " profile=" + formatInt(format, MediaFormat.KEY_PROFILE, -1) +
                " level=" + formatInt(format, MediaFormat.KEY_LEVEL, -1) +
                " colorFormat=" + formatInt(format, MediaFormat.KEY_COLOR_FORMAT, -1) +
                " rotation=" + formatInt(format, MediaFormat.KEY_ROTATION, 0) +
                " trackBitrate=" + formatInt(format, MediaFormat.KEY_BIT_RATE, -1) +
                " averageContainerBitrate=" + estimatedBitrate + " bytes=" + bytes;
    }

    private static String decoderCandidates(Context context, MediaFormat format) {
        String mime = format.getString(MediaFormat.KEY_MIME);
        String preferred = null;
        try {
            MediaCodecList decoders = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            preferred = decoders.findDecoderForFormat(format);
            int reported = 0;
            for (android.media.MediaCodecInfo codec : decoders.getCodecInfos()) {
                if (codec.isEncoder() || !java.util.Arrays.asList(codec.getSupportedTypes()).contains(mime)) continue;
                android.media.MediaCodecInfo.CodecCapabilities caps = codec.getCapabilitiesForType(mime);
                StringBuilder profiles = new StringBuilder();
                for (int i = 0; i < Math.min(20, caps.profileLevels.length); i++) {
                    android.media.MediaCodecInfo.CodecProfileLevel level = caps.profileLevels[i];
                    profiles.append(level.profile).append('/').append(level.level).append(' ');
                }
                WallpaperTrace.event(context, "codec advertises", codec.getName() +
                        (Build.VERSION.SDK_INT >= 29 ? " hardware=" + codec.isHardwareAccelerated() : "") +
                        " match=" + caps.isFormatSupported(format) + " profile/level=" + profiles +
                        " colorFormats=" + java.util.Arrays.toString(caps.colorFormats));
                if (++reported == 8) break;
            }
        }
        catch (RuntimeException failure) {
            WallpaperTrace.event(context, "codec list unavailable", failure.getClass().getSimpleName());
        }
        return preferred;
    }

    private static boolean videoFitsLowRam(Context context, Uri uri) throws IOException {
        return fitsLowRam(readVideoFormat(context, uri, localFile(context, uri)));
    }

    /** The surface displays this exact asset; metadata is read off the UI thread. */
    public static boolean inspectPlayback(Context context, Uri uri, String role, boolean lowRam) throws IOException {
        File file = localFile(context, uri);
        try {
            MediaFormat format = readVideoFormat(context, uri, file);
            WallpaperTrace.event(context, "playback source " + role, videoDescription(format, file == null ? -1 : file.length()));
            return !lowRam || fitsLowRam(format);
        } catch (IOException | RuntimeException failure) {
            if (lowRam) throw failure;
            WallpaperTrace.event(context, "playback metadata unavailable " + role, failure.getClass().getSimpleName());
            return true; // Metadata is diagnostic-only on the non-low-RAM playback path.
        }
    }

    private static void prepareVideo(Context context, File source, File output, int width, int height,
                                     float fps, boolean lowRam, ImportObserver observer) throws IOException {
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        android.view.WindowManager wm = (android.view.WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) wm.getDefaultDisplay().getRealMetrics(metrics);
        int legacyHeight = WallpaperVideoPolicy.outputHeight(width, height, lowRam);
        int target = WallpaperVideoPolicy.outputHeight(width, height, false);
        if (target > legacyHeight && WallpaperVideoPolicy.tryDisplayQuality(lowRam, metrics.widthPixels, metrics.heightPixels)) {
            try {
                exportVideo(context, source, output, width, height, fps, target, false, observer);
                WallpaperVideoProbe.Result check = WallpaperVideoProbe.firstFrame(context, output);
                if (check == WallpaperVideoProbe.Result.FRAME) return;
                if (check == WallpaperVideoProbe.Result.MEMORY_LIMIT) throw new MediaFailure(R.string.wallpaper_memory_error);
                WallpaperTrace.event(context, "resolution fallback", "display-quality output probe=" + check);
            } catch (WallpaperVideoPreparation.EncoderFailure failure) {
                WallpaperTrace.event(context, "resolution fallback", "display-quality encoder refused requested output");
            }
            // Retry from the staged original, never from the first encoded output.
            if (output.exists() && !output.delete()) throw new IOException("Could not discard previous export attempt");
        }
        exportVideo(context, source, output, width, height, fps, legacyHeight, lowRam, observer);
    }

    private static void exportVideo(Context context, File source, File output, int width, int height, float fps,
                                    int outputHeight, boolean legacy, ImportObserver observer) throws IOException {
        int bitrate = WallpaperVideoPolicy.targetBitrate(width, height, outputHeight, fps, legacy);
        WallpaperTrace.event(context, "encode request", "target=" + Math.round((double)width * outputHeight / height)
                + "x" + outputHeight + " fpsCap=" + WallpaperVideoPolicy.MAX_FPS + " targetBitrate=" + bitrate
                + " mode=VBR profile=encoder-negotiated input=surface HDR=SDR legacyLowRamTier=" + legacy);
        WallpaperVideoPreparation.prepare(context, source, output, outputHeight, bitrate, observer);
    }

    private static String containerSignature(File file) throws IOException {
        byte[] header = new byte[12];
        try (FileInputStream input = new FileInputStream(file)) {
            if (input.read(header) != header.length) return "short header";
        }
        if (header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p') return "ISO-BMFF";
        if ((header[0] & 255) == 0x1A && (header[1] & 255) == 0x45 && (header[2] & 255) == 0xDF && (header[3] & 255) == 0xA3) return "EBML";
        return "unrecognized signature";
    }

    public static void openVideo(Context context, MediaPlayer player, Uri uri) throws IOException {
        File local = localFile(context, uri);
        if (local != null) {
            try (FileInputStream file = new FileInputStream(local)) { player.setDataSource(file.getFD()); }
        }
        else {
            // Legacy persisted grants still work; new imports have seekable app-private backing.
            if (!"content".equals(uri.getScheme())) throw new FileNotFoundException("Invalid video source");
            try (AssetFileDescriptor file = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (file == null) throw new FileNotFoundException("Video unavailable");
                if (file.getDeclaredLength() < 0) player.setDataSource(file.getFileDescriptor());
                else player.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getDeclaredLength());
            }
        }
    }

    /** Stage an owned, verified source while the picker read grant is still usable. */
    public static Uri importDocument(Context context, Uri picked, int type,
                                     ImportObserver observer) throws IOException {
        if (picked == null || !"content".equals(picked.getScheme())) throw new MediaFailure(R.string.wallpaper_read_error);
        File dir = directory(context);
        if ((!dir.isDirectory() && !dir.mkdirs()) || !dir.isDirectory()) throw new MediaFailure(R.string.wallpaper_storage_error);
        if (type != HomeWallpaperStore.TYPE_IMAGE && type != HomeWallpaperStore.TYPE_VIDEO) throw new MediaFailure(R.string.wallpaper_read_error);
        final boolean video = type == HomeWallpaperStore.TYPE_VIDEO;
        File asset = File.createTempFile(ASSET_PREFIX, video ? ".video" : ".image", dir);
        boolean complete = false;
        try {
            if (video) {
                if (Build.VERSION.SDK_INT < 27) throw new MediaFailure(R.string.wallpaper_video_android_version);
                WallpaperTrace.device(context);
                WallpaperTrace.event(context, "import", "copying source to private storage");
                long bytes = copyDocument(context, picked, asset, MAX_VIDEO_BYTES, R.string.wallpaper_size_error, observer);
                WallpaperTrace.event(context, "import copied", "bytes=" + bytes + " container=" + containerSignature(asset));
                if (bytes == 0) throw new MediaFailure(R.string.wallpaper_video_decode_error);
                MediaFormat format = readVideoFormat(context, null, asset);
                WallpaperTrace.event(context, "metadata", videoDescription(format, bytes));
                long duration = format.containsKey(MediaFormat.KEY_DURATION) ? format.getLong(MediaFormat.KEY_DURATION) : 0;
                WallpaperTrace.event(context, "import duration", "microseconds=" + duration);
                if (!WallpaperVideoPolicy.validDuration(duration)) throw new MediaFailure(duration > 0
                        ? R.string.wallpaper_video_duration : R.string.wallpaper_video_decode_error);
                final int width = formatInt(format, MediaFormat.KEY_WIDTH, 0);
                final int height = formatInt(format, MediaFormat.KEY_HEIGHT, 0);
                final float fps = frameRate(format);
                if (!WallpaperVideoPolicy.safeSource(width, height, fps)) throw new MediaFailure(R.string.wallpaper_video_prepare_error);
                if (observer.isCancelled()) throw new IOException("Wallpaper import cancelled");
                String preferred = decoderCandidates(context, format);
                WallpaperTrace.event(context, "codec preferred", preferred == null ? "none advertised" : preferred);
                boolean lowRam = isLowRam(context);
                boolean direct = WallpaperVideoPolicy.direct(width, height, fps);
                WallpaperVideoProbe.Result probe = direct ? WallpaperVideoProbe.firstFrame(context, asset) : null;
                if (probe == WallpaperVideoProbe.Result.MEMORY_LIMIT) throw new MediaFailure(R.string.wallpaper_memory_error);
                boolean normalized = false;
                if (probe != WallpaperVideoProbe.Result.FRAME) {
                    File prepared = File.createTempFile(ASSET_PREFIX, ".video", dir);
                    try {
                        WallpaperTrace.event(context, "compatibility preparation", direct
                                ? "direct probe did not deliver a frame" : "source exceeds the direct playback size/rate target");
                        observer.onProgress(-1);
                        int rotation = formatInt(format, MediaFormat.KEY_ROTATION, 0);
                        boolean portraitRotation = Math.abs(rotation) % 180 == 90;
                        prepareVideo(context, asset, prepared,
                                portraitRotation ? height : width, portraitRotation ? width : height, fps, lowRam, observer);
                        MediaFormat output = readVideoFormat(context, null, prepared);
                        WallpaperTrace.event(context, "compatibility output", videoDescription(output, prepared.length()));
                        if (!"video/avc".equals(output.getString(MediaFormat.KEY_MIME)) || !fitsLowRam(output)
                                || !output.containsKey(MediaFormat.KEY_DURATION)
                                || !WallpaperVideoPolicy.validDuration(output.getLong(MediaFormat.KEY_DURATION)))
                            throw new IOException("Compatibility output is outside the wallpaper budget");
                        deleteAsset(asset); // Only the private staging copy; never the picker document.
                        asset = prepared;
                        normalized = true;
                    } catch (IOException | RuntimeException e) {
                        deleteAsset(prepared);
                        WallpaperTrace.event(context, "compatibility stage refused", e.getClass().getSimpleName());
                        // Detached queues can fail on some hosts. A bounded original with a matching
                        // decoder may still prove itself on the attached preview. Never try huge originals.
                        if (!direct || preferred == null || observer.isCancelled())
                            throw new MediaFailure(R.string.wallpaper_video_prepare_error, e);
                    }
                }
                if (observer.isCancelled()) throw new IOException("Wallpaper import cancelled");
                if (!pendingPreviewFile(asset).createNewFile()) throw new MediaFailure(R.string.wallpaper_storage_error);
                Bitmap poster;
                if (!normalized && probe != WallpaperVideoProbe.Result.FRAME) poster = decodeImage(context, null, 480);
                else {
                    try { poster = extractVideoPoster(context, null, asset, lowRam ? 480 : MAX_VIDEO_POSTER_EDGE); }
                    catch (IOException | RuntimeException | OutOfMemoryError failure) {
                        reportFailure(context, "Video poster unavailable; using default artwork", failure);
                        poster = decodeImage(context, null, 480);
                    }
                }
                writeBitmap(poster, posterFile(asset));
                WallpaperTrace.event(context, "import staged", "display=" + (normalized ? "prepared" : "original bytes")
                        + " compatibilityCopy=" + normalized + "; requiresPreview=true");
            }
            else {
                // Preserve the encoded original (including orientation) and render from the
                // private copy. Never bake a phone-sized JPEG into the saved wallpaper.
                copyDocument(context, picked, asset, MAX_IMAGE_BYTES, R.string.wallpaper_image_size_error, observer);
                Uri local = Uri.fromParts(ASSET_SCHEME, asset.getName(), null);
                try { decodeImage(context, local, LOW_MEMORY_IMAGE_EDGE).recycle(); }
                catch (FileNotFoundException | MediaFailure e) { throw e; }
                catch (IOException | IllegalArgumentException e) {
                    int reason = Build.VERSION.SDK_INT >= 28 && e instanceof ImageDecoder.DecodeException &&
                            ((ImageDecoder.DecodeException)e).getError() == ImageDecoder.DecodeException.SOURCE_EXCEPTION
                            ? R.string.wallpaper_read_error : R.string.wallpaper_image_decode_error;
                    throw new MediaFailure(reason, e);
                }
            }
            complete = true;
            return Uri.fromParts(ASSET_SCHEME, asset.getName(), null);
        }
        finally {
            if (!complete) deleteAsset(asset);
        }
    }

    private static long copyDocument(Context context, Uri picked, File asset, long limit, int sizeError, ImportObserver observer) throws IOException {
        try (InputStream source = openDocument(context, picked); FileOutputStream out = new FileOutputStream(asset)) {
            long bytes = WallpaperCopy.copy(source, out, limit, observer::isCancelled);
            out.getFD().sync();
            return bytes;
        }
        catch (WallpaperCopy.TooLarge e) { throw new MediaFailure(sizeError, e); }
    }

    private static void writeBitmap(Bitmap bitmap, File file) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            Bitmap.CompressFormat format = bitmap.hasAlpha() ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
            if (!bitmap.compress(format, 94, out)) throw new IOException("Wallpaper asset write failed");
            out.getFD().sync();
        }
        catch (IOException e) { throw new MediaFailure(R.string.wallpaper_storage_error, e); }
        finally { bitmap.recycle(); } // This temporary bitmap was not handed to any view.
    }

    private static void deleteAsset(File asset) {
        asset.delete();
        posterFile(asset).delete();
        pendingPreviewFile(asset).delete();
    }

    public static void discardDraft(Context context, Uri uri) {
        File candidate = localFile(context, uri);
        if (candidate == null) return;
        String applied = PreferenceManager.getDefaultSharedPreferences(context).getString(HomeWallpaperStore.KEY_URI, "");
        if (!uri.toString().equals(applied)) deleteAsset(candidate);
    }

    public static void pruneDrafts(Context context, Uri currentDraft) {
        File draft = localFile(context, currentDraft);
        File applied = localFile(context, Uri.parse(PreferenceManager.getDefaultSharedPreferences(context)
                .getString(HomeWallpaperStore.KEY_URI, "")));
        File[] files = directory(context).listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - MAX_DRAFT_AGE;
        for (File file : files) {
            if (ASSET_NAME.matcher(file.getName()).matches() && file.lastModified() < cutoff &&
                    !file.equals(applied) && !file.equals(draft)) deleteAsset(file);
        }
    }

    /** Only publish a selection after its backing asset and its preference commit both succeeded. */
    public static Uri apply(Context context, Uri uri, int type, int dim, int blur) throws IOException {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String oldUri = prefs.getString(HomeWallpaperStore.KEY_URI, "");
        int oldType = prefs.getInt(HomeWallpaperStore.KEY_TYPE, HomeWallpaperStore.TYPE_DEFAULT);
        int oldDim = prefs.getInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.DEFAULT_DIM);
        int oldBlur = prefs.getInt(HomeWallpaperStore.KEY_BLUR, HomeWallpaperStore.DEFAULT_BLUR);
        Uri durable = uri;
        boolean existingGrant = uri != null && localFile(context, uri) == null
                && "content".equals(uri.getScheme()) && uri.toString().equals(oldUri) && type == oldType;
        boolean committed = false;
        try {
            if (durable != null && !existingGrant) {
                File file = localFile(context, durable);
                if (type == HomeWallpaperStore.TYPE_VIDEO && needsVideoPreview(context, durable))
                    throw new MediaFailure(R.string.wallpaper_video_verify_first);
                if (file == null || file.length() == 0 || (type == HomeWallpaperStore.TYPE_VIDEO && posterFile(file).length() == 0)) {
                    throw new MediaFailure(R.string.wallpaper_read_error);
                }
            }
            String applied = durable != null ? durable.toString() : "";
            committed = edit(prefs, applied, durable == null ? HomeWallpaperStore.TYPE_DEFAULT : type,
                    HomeWallpaperStore.clampDim(dim), HomeWallpaperStore.clampBlur(blur)).commit();
            if (!committed) {
                // commit() updates the in-memory map even when the disk write fails.
                edit(prefs, oldUri, oldType, oldDim, oldBlur).apply();
                throw new MediaFailure(R.string.wallpaper_save_error);
            }
            if (type == HomeWallpaperStore.TYPE_VIDEO && durable != null)
                WallpaperTrace.event(context, "apply", "private source committed; blur=" + blur + " dim=" + dim);
            if (!Objects.equals(applied, oldUri)) {
                Uri previous = Uri.parse(oldUri);
                discardDraft(context, previous);
                if ("content".equals(previous.getScheme())) {
                    try { context.getContentResolver().releasePersistableUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (SecurityException ignored) { /* Old persisted permission may already be gone. */ }
                }
            }
            return durable;
        }
        finally {
            if (!committed && !Objects.equals(uri, durable)) discardDraft(context, durable);
        }
    }

    private static SharedPreferences.Editor edit(SharedPreferences prefs, String uri, int type, int dim, int blur) {
        return prefs.edit().putString(HomeWallpaperStore.KEY_URI, uri).putInt(HomeWallpaperStore.KEY_TYPE, type)
                .putInt(HomeWallpaperStore.KEY_DIM, dim).putInt(HomeWallpaperStore.KEY_BLUR, blur);
    }

    public static int reportFailure(Context context, String stage, Throwable error) {
        int message = error instanceof MediaFailure ? ((MediaFailure)error).message
                : error instanceof OutOfMemoryError ? R.string.wallpaper_memory_error
                : error instanceof SecurityException || error instanceof FileNotFoundException ? R.string.wallpaper_read_error
                : R.string.wallpaper_storage_error;
        WallpaperTrace.event(context, stage, error.getClass().getSimpleName() + ": " + context.getString(message));
        return message;
    }
}
