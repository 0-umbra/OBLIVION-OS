package com.oblivion.os.core;

import android.app.Activity;
import android.app.Dialog;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import com.oblivion.os.R;

public class PreloaderDialog {
    private final Activity activity;
    private Dialog dialog;
    private Runnable onBack;

    public void setOnBack(Runnable onBack) { this.onBack = onBack; }

    public PreloaderDialog(Activity activity) {
        this.activity = activity;
    }

    private void create() {
        if (dialog != null) return;
        dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != KeyEvent.KEYCODE_BACK || onBack == null) return false;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) onBack.run();
            return true;
        });
        dialog.setContentView(R.layout.preloader_dialog);

        Window window = dialog.getWindow();
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    public synchronized void show(int textResId) {
        // Guard against async callbacks that arrive after the host activity was
        // finished or destroyed (BadTokenException) and against a missing host.
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (isShowing()) return;
        close();
        if (dialog == null) create();
        ((TextView)dialog.findViewById(R.id.TextView)).setText(textResId);
        try {
            dialog.show();
            // Separate window: keep the gesture indicator hidden.
            AppUtils.hideSystemUI(dialog.getWindow());
        }
        catch (WindowManager.BadTokenException e) {
            // The activity window went away between the guard above and show().
            dialog = null;
        }
    }

    public void showOnUiThread(final int textResId) {
        if (activity == null) return;
        activity.runOnUiThread(() -> show(textResId));
    }

    public synchronized void close() {
        try {
            if (dialog != null) {
                dialog.dismiss();
            }
        }
        catch (Exception e) {}
    }

    public void closeOnUiThread() {
        if (activity == null) return;
        activity.runOnUiThread(this::close);
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }
}
