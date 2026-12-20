package com.oblivion.os.contentdialog;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.oblivion.os.R;
import com.oblivion.os.container.Container;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.StringUtils;

import java.io.File;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class StorageInfoDialog extends ContentDialog {
    public StorageInfoDialog(@NonNull Activity activity, Container container) {
        super(activity, R.layout.container_storage_info_dialog);
        setTitle(R.string.storage_info);
        setIcon(R.drawable.icon_info);

        AtomicLong driveCSize = new AtomicLong();
        driveCSize.set(0);

        AtomicLong cacheSize = new AtomicLong();
        cacheSize.set(0);

        AtomicLong totalSize = new AtomicLong();
        totalSize.set(0);

        final TextView tvDriveCSize = findViewById(R.id.TVDriveCSize);
        final TextView tvCacheSize = findViewById(R.id.TVCacheSize);
        final TextView tvTotalSize = findViewById(R.id.TVTotalSize);
        final TextView tvUsedSpace = findViewById(R.id.TVUsedSpace);
        final CircularProgressIndicator circularProgressIndicator = findViewById(R.id.CircularProgressIndicator);

        // Material measures its view to fit the column but still draws the fixed
        // indicator diameter. Fit the drawing (including its insets), not just the view.
        final int preferredDiameter = circularProgressIndicator.getIndicatorSize();
        final int insets = circularProgressIndicator.getIndicatorInset() * 2;
        View ringSlot = findViewById(R.id.StorageRingSlot);
        ringSlot.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int diameter = Math.min(preferredDiameter, right - left - insets);
            if (diameter >= circularProgressIndicator.getTrackThickness() * 2
                    && diameter != circularProgressIndicator.getIndicatorSize()) {
                circularProgressIndicator.setIndicatorSize(diameter);
                circularProgressIndicator.requestLayout();
            }
        });

        final long internalStorageSize = FileUtils.getInternalStorageSize();

        Runnable updateUI = () -> {
            tvDriveCSize.setText(StringUtils.formatBytes(driveCSize.get()));
            tvCacheSize.setText(StringUtils.formatBytes(cacheSize.get()));
            tvTotalSize.setText(StringUtils.formatBytes(totalSize.get()));

            int progress = (int)(((double)totalSize.get() / internalStorageSize) * 100);
            tvUsedSpace.setText(progress+"%");
            circularProgressIndicator.setProgress(progress, true);
        };

        // Empty directory trees do not emit any size callbacks. Never leave
        // a fresh container's size fields and gauge blank while scanning.
        updateUI.run();

        File rootDir = container.getRootDir();
        final File driveCDir = new File(rootDir, ".wine/drive_c");
        final File containerCacheDir = new File(rootDir, ".cache");
        final File globalCacheDir = activity.getCacheDir();
        final AtomicLong lastIdleTimeRef = new AtomicLong(System.nanoTime());
        final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

        final Callback<Long> onAddSize = (size) -> {
            totalSize.addAndGet(size);
            final long frameTime = 1000000000L / 60;
            long now = System.nanoTime();

            long lastIdleTime = lastIdleTimeRef.get();
            lastIdleTime = lastIdleTime <= (now - frameTime) ? now + frameTime : lastIdleTime + frameTime;
            long delayNanos = lastIdleTime - now;
            lastIdleTimeRef.set(lastIdleTime);

            scheduler.schedule(() -> activity.runOnUiThread(updateUI), delayNanos, TimeUnit.NANOSECONDS);
        };

        FileUtils.getSizeAsync(driveCDir, (size) -> {
            driveCSize.addAndGet(size);
            onAddSize.call(size);
        });

        FileUtils.getSizeAsync(containerCacheDir, (size) -> {
            cacheSize.addAndGet(size);
            onAddSize.call(size);
        });

        FileUtils.getSizeAsync(globalCacheDir, (size) -> {
            cacheSize.addAndGet(size);
            onAddSize.call(size);
        });

        ((TextView)findViewById(R.id.BTCancel)).setText(R.string.clear_cache);
        setOnCancelCallback(() -> {
            FileUtils.clear(containerCacheDir);
            FileUtils.clear(globalCacheDir);

            container.putExtra("desktopTheme", null);
            container.saveData();
        });
    }
}
