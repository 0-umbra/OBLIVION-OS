package com.oblivion.os.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.PersistableBundle;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.oblivion.os.core.diagnostics.DiagnosticLog;

import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Sparse stage events only, never media paths, URIs, credentials, images, or per-frame logs. */
public final class WallpaperTrace {
    private static final String TAG = "OBLIVION-Wallpaper";
    private static final ThreadPoolExecutor WRITER = new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), r -> new Thread(r, "wallpaper-diagnostics"),
            new ThreadPoolExecutor.DiscardOldestPolicy());
    private static final AtomicBoolean DEVICE_RECORDED = new AtomicBoolean();
    static { WRITER.allowCoreThreadTimeOut(true); }

    private WallpaperTrace() {}

    public static void event(Context context, String stage, String details) {
        String message = stage + " " + details;
        Log.d(TAG, message);
        Context app = context.getApplicationContext();
        WRITER.execute(() -> DiagnosticLog.event(app, "WALLPAPER", message));
    }

    public static void device(Context context) {
        if (!DEVICE_RECORDED.compareAndSet(false, true)) return;
        Context app = context.getApplicationContext();
        WRITER.execute(() -> {
            try {
                ActivityManager manager = (ActivityManager)app.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
                if (manager != null) manager.getMemoryInfo(memory);
                String renderer = PreferenceManager.getDefaultSharedPreferences(app).getString("gpu_renderer", "");
                if (renderer.isEmpty()) renderer = GPUHelper.glGetRenderer(app);
                int vulkan = 0;
                for (android.content.pm.FeatureInfo feature : app.getPackageManager().getSystemAvailableFeatures()) {
                    if (PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(feature.name)) vulkan = feature.version;
                }
                event(app, "device", "api=" + Build.VERSION.SDK_INT + " model=" + Build.MODEL +
                        " abi=" + Arrays.toString(Build.SUPPORTED_ABIS) + " lowRam=" + WallpaperMedia.isLowRam(app) +
                        " totalMiB=" + (memory.totalMem >> 20) + " availableMiB=" + (memory.availMem >> 20) +
                        " pressure=" + memory.lowMemory + " renderer=" + renderer +
                        " GLES=" + (manager == null ? "unknown" : manager.getDeviceConfigurationInfo().getGlEsVersion()) +
                        " VulkanFeature=0x" + Integer.toHexString(vulkan));
            }
            catch (RuntimeException | LinkageError failure) { event(app, "device snapshot unavailable", failure.getClass().getSimpleName()); }
        });
    }

    /** MediaPlayer is allowed to omit or anonymize values on a vendor device. */
    public static String playerMetrics(MediaPlayer player) {
        try {
            PersistableBundle metrics = player.getMetrics();
            if (metrics != null) return "codec=" + metrics.getString(MediaPlayer.MetricsConstants.CODEC_VIDEO, "unreported") +
                    " frames=" + metrics.getInt(MediaPlayer.MetricsConstants.FRAMES, -1) +
                    " dropped=" + metrics.getInt(MediaPlayer.MetricsConstants.FRAMES_DROPPED, -1);
        }
        catch (RuntimeException ignored) { }
        return "codec/frames/dropped=unreported";
    }
}
