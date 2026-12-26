package com.oblivion.os.core;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.preference.PreferenceManager;

/** Short, interruptible launcher effects. Click and accessibility behavior stay native. */
public final class WorkspaceMotion {
    public static final String REDUCE_MOTION = "reduce_workspace_motion";
    public static final String INTENSITY = "workspace_motion_intensity";
    public static int intensity(Context context) {
        return Math.min(2, Math.max(0, PreferenceManager.getDefaultSharedPreferences(context).getInt(INTENSITY, 0)));
    }
    public static long duration(Context context, long standard) {
        return !enabled(context) ? 0 : intensity(context) == 1 ? Math.max(1, standard * 55 / 100) : standard;
    }
    private WorkspaceMotion() {}

    public static boolean enabled(Context context) {
        return intensity(context) != 2 && !PreferenceManager.getDefaultSharedPreferences(context).getBoolean(REDUCE_MOTION, false)
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    public static void press(View view) {
        view.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                if (!enabled(v.getContext())) {
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                } else {
                    float scale = action == MotionEvent.ACTION_DOWN && v.isEnabled() ? .975f : 1f;
                    v.animate().scaleX(scale).scaleY(scale).setDuration(duration(v.getContext(), 115)).setInterpolator(new DecelerateInterpolator()).start();
                }
            }
            return false;
        });
    }

    public static void reveal(View view) {
        if (!enabled(view.getContext())) return;
        view.animate().cancel();
        view.setAlpha(.78f);
        view.animate().alpha(1f).setDuration(duration(view.getContext(), 160)).setInterpolator(new DecelerateInterpolator()).start();
    }
    public static void confirmed(View view, int text) {
        View host = view.getRootView().findViewById(android.R.id.content);
        if (!(host instanceof android.widget.FrameLayout)) return;
        android.widget.FrameLayout root = (android.widget.FrameLayout) host;
        android.widget.TextView badge = new android.widget.TextView(view.getContext(), null, android.R.attr.textViewStyle);
        badge.setText(view.getResources().getString(text));
        badge.setTextColor(android.graphics.Color.rgb(244, 241, 234));
        badge.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        badge.setBackgroundResource(com.oblivion.os.R.drawable.workspace_glass);
        int padding = Math.round(12 * view.getResources().getDisplayMetrics().density);
        badge.setPadding(padding, padding / 2, padding, padding / 2);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(-2, -2,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = padding * 2;
        root.addView(badge, lp);
        if (enabled(view.getContext())) {
            badge.setScaleX(.92f);
            badge.setScaleY(.92f);
            badge.animate().scaleX(1f).scaleY(1f).setDuration(duration(view.getContext(), 150)).start();
        }
        badge.postDelayed(() -> root.removeView(badge), 1700);
    }
}
