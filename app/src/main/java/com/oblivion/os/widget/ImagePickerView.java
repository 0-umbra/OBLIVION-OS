package com.oblivion.os.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import androidx.annotation.Nullable;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.ImageUtils;
import com.oblivion.os.core.UnitUtils;
import com.oblivion.os.core.WallpaperMedia;
import com.oblivion.os.core.WineThemeManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Guest image picker. Browse stages an image; the container editor owns the commit. */
public class ImagePickerView extends View implements View.OnClickListener {
    private final Bitmap icon;
    private final RectF iconBounds = new RectF();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String selectedSource = WineThemeManager.DEFAULT_WALLPAPER_ID;
    private File existingFile;
    private File stagedFile;
    private Runnable pickDocument;
    private PopupWindow popup;
    private int generation;
    private boolean loading;
    private boolean keepDraftOnDetach;
    private Uri pendingUri;

    public ImagePickerView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        icon = BitmapFactory.decodeResource(context.getResources(), R.drawable.icon_image_picker);
        setBackgroundResource(R.drawable.combo_box);
        setContentDescription(context.getString(R.string.guest_wallpaper_choose));
        setFocusable(true);
        setOnClickListener(this);
    }

    public String getSelectedSource() { return selectedSource; }
    public File getStagedFile() { return "user-wallpaper".equals(selectedSource) ? stagedFile : null; }
    public boolean isLoading() { return loading; }

    public File takeStagedFile() {
        File file = getStagedFile();
        if (file != null) stagedFile = null;
        return file;
    }

    public void restoreStagedFile(File file) {
        if (file != null && file.isFile()) {
            stagedFile = file;
            selectedSource = "user-wallpaper";
        }
    }

    /** Preserve only a bounded app-cache PNG or the transient picker URI across recreation. */
    public Bundle saveDraft() {
        Bundle draft = new Bundle();
        draft.putString("source", selectedSource);
        if (stagedFile != null) draft.putString("file", stagedFile.getName());
        if (pendingUri != null) draft.putParcelable("pending", pendingUri);
        keepDraftOnDetach = stagedFile != null;
        return draft;
    }

    public void restoreDraft(Bundle draft) {
        if (draft == null) return;
        String name = draft.getString("file", "");
        if (name.matches("guest-wallpaper-[0-9]+\\.png")) {
            File file = new File(getContext().getCacheDir(), name);
            if (file.isFile() && !java.nio.file.Files.isSymbolicLink(file.toPath())) stagedFile = file;
        }
        String restored = draft.getString("source", selectedSource);
        if (!"user-wallpaper".equals(restored) || stagedFile != null || (existingFile != null && existingFile.isFile())) {
            selectedSource = restored;
        }
        Uri pending = draft.getParcelable("pending");
        if (pending != null) post(() -> { if (isAttachedToWindow()) stage(pending); });
    }

    public void resumeDraft() { keepDraftOnDetach = false; }

    public void configure(String selectedSource, File existingFile, Runnable pickDocument) {
        this.selectedSource = selectedSource;
        this.existingFile = existingFile;
        this.pickDocument = pickDocument;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float edge = Math.max(0, h - UnitUtils.dpToPx(12));
        float x = (w - edge) * .5f - UnitUtils.dpToPx(16);
        iconBounds.set(x, (h - edge) * .5f, x + edge, (h + edge) * .5f);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawBitmap(icon, null, iconBounds, paint);
    }

    public void stage(Uri uri) {
        final Context app = getContext().getApplicationContext();
        final int request = ++generation;
        loading = true;
        pendingUri = uri;
        WallpaperMedia.IMPORT.execute(() -> {
            File file = null;
            Bitmap bitmap = null;
            boolean success = false;
            try {
                bitmap = WallpaperMedia.decodeImage(app, uri, WallpaperMedia.isLowRam(app) ? 1280 : 2560);
                file = File.createTempFile("guest-wallpaper-", ".png", app.getCacheDir());
                try (FileOutputStream stream = new FileOutputStream(file)) {
                    success = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
                    if (success) stream.getFD().sync();
                }
            }
            catch (IOException | RuntimeException | OutOfMemoryError ignored) { success = false; }
            finally { if (bitmap != null) bitmap.recycle(); }
            final File result = file;
            final boolean valid = success;
            ui.post(() -> {
                if (request != generation || !isAttachedToWindow()) {
                    if (result != null) result.delete();
                    return;
                }
                loading = false;
                pendingUri = null;
                if (!valid) {
                    if (result != null) result.delete();
                    AppUtils.showToast(getContext(), R.string.guest_wallpaper_failed);
                    return;
                }
                if (stagedFile != null) stagedFile.delete();
                stagedFile = result;
                selectedSource = "user-wallpaper";
                AppUtils.showToast(getContext(), R.string.guest_wallpaper_staged);
            });
        });
    }

    @Override public void onClick(View anchor) {
        if (loading) return;
        Context app = getContext().getApplicationContext();
        LayoutInflater inflater = LayoutInflater.from(getContext());
        View view = inflater.inflate(R.layout.image_picker_view, null);
        LinearLayout list = view.findViewById(R.id.LLImageList);
        final File custom = stagedFile != null ? stagedFile : existingFile;
        String[] sources = custom != null && custom.isFile()
                ? new String[]{"wallpaper-1", "wallpaper-2", "wallpaper-3", "user-wallpaper"}
                : new String[]{"wallpaper-1", "wallpaper-2", "wallpaper-3"};
        for (final String source : sources) {
            View item = inflater.inflate(R.layout.image_picker_list_item, list, false);
            ImageView thumb = item.findViewById(R.id.ImageView);
            thumb.setContentDescription(source);
            WallpaperMedia.IMPORT.execute(() -> {
                Bitmap bitmap = source.equals("user-wallpaper") ? WineThemeManager.decodeUserWallpaper(custom, 240)
                        : ImageUtils.getBitmapFromAsset(app, "wallpapers/" + source + "/image.png", 240);
                ui.post(() -> {
                    if (thumb.isAttachedToWindow()) thumb.setImageBitmap(bitmap);
                    else if (bitmap != null) bitmap.recycle();
                });
            });
            if (source.equals(selectedSource)) item.setBackgroundResource(R.drawable.bordered_panel);
            item.setOnClickListener(v -> {
                selectedSource = source;
                if (popup != null) popup.dismiss();
            });
            list.addView(item);
        }
        view.findViewById(R.id.BTBrowse).setOnClickListener(v -> {
            if (popup != null) popup.dismiss();
            if (pickDocument != null) pickDocument.run();
        });
        popup = AppUtils.showPopupWindow(anchor, view, 0, 200);
    }

    @Override protected void onDetachedFromWindow() {
        generation++;
        loading = false;
        if (popup != null) { popup.dismiss(); popup = null; }
        if (stagedFile != null && !keepDraftOnDetach) stagedFile.delete();
        stagedFile = null;
        pendingUri = null;
        super.onDetachedFromWindow();
    }
}
