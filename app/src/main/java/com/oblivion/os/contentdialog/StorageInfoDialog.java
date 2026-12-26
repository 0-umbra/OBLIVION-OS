package com.oblivion.os.contentdialog;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.oblivion.os.R;
import com.oblivion.os.container.Container;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.StringUtils;
import com.oblivion.os.core.WorkspaceMotion;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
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

        final boolean[] counted = {false};
        final int[] displayedTarget = {0};
        final ValueAnimator count = ValueAnimator.ofFloat(0f, 1f);
        count.setDuration(220);
        count.addUpdateListener(animation -> tvUsedSpace.setText(Math.round(displayedTarget[0]
                * (float) animation.getAnimatedValue()) + "%"));
        tvUsedSpace.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { count.cancel(); }
        });
        Runnable updateUI = () -> {
            tvDriveCSize.setText(StringUtils.formatBytes(driveCSize.get()));
            tvCacheSize.setText(StringUtils.formatBytes(cacheSize.get()));
            tvTotalSize.setText(StringUtils.formatBytes(totalSize.get()));

            int progress = (int)(((double)totalSize.get() / internalStorageSize) * 100);
            displayedTarget[0] = progress;
            boolean motion = WorkspaceMotion.enabled(activity);
            if (!counted[0] && progress > 0 && motion && tvUsedSpace.isShown()) {
                counted[0] = true;
                count.start();
            } else if (!count.isRunning()) tvUsedSpace.setText(progress + "%");
            circularProgressIndicator.setProgress(progress, motion);
        };

        // Empty directory trees do not emit any size callbacks. Never leave
        // a fresh container's size fields and gauge blank while scanning.
        updateUI.run();

        File rootDir = container.getRootDir();
        final File driveCDir = new File(rootDir, ".wine/drive_c");
        final File containerCacheDir = new File(rootDir, ".cache");
        final File globalCacheDir = activity.getCacheDir();
        final Handler ui = new Handler(Looper.getMainLooper());
        final AtomicBoolean queued = new AtomicBoolean();
        final Callback<Long> onAddSize = size -> {
            totalSize.addAndGet(size);
            // File callbacks can arrive per entry; coalesce instead of enqueueing one UI frame per file.
            if (queued.compareAndSet(false, true)) ui.postDelayed(() -> {
                queued.set(false);
                if (!activity.isDestroyed()) updateUI.run();
            }, 64);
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
