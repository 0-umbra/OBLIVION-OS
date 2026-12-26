package com.oblivion.os.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import androidx.preference.PreferenceManager;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.WorkspaceMotion;

/**
 * One movable handle controls both edge panels. The transparent centre
 * accepts dismissal gestures only while the panels are open or closing.
 */
public final class SessionEdgeDrawers extends FrameLayout {
    private Edge input, session;
    private ImageButton handle;
    private View centreDismiss;
    private boolean closing;
    private int edgesClosing;
    private Runnable onOpen;
    private final int[] location = new int[2];
    private float downRawX, downRawY, downTranslationX, downTranslationY;
    private boolean dragged;
    private boolean ignoreGesture;
    private float fractionX = .5f, fractionY;
    private boolean migratePosition;
    private float legacyX, legacyY;
    private int closedOpacity = 78;
    private int handleSize = 48;
    private static final String SIZE = "session_handle_size_dp";
    private static final String OPACITY = "session_handle_opacity_percent";
    private static final String POS_X = "session_handle_fraction_x";
    private static final String POS_Y = "session_handle_fraction_y";
    private final int touchSlop;

    public SessionEdgeDrawers(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        input = new Edge(R.id.NavigationView, -1);
        session = new Edge(R.id.SessionActions, 1);
        handle = findViewById(R.id.ToggleSessionMenu);
        centreDismiss = findViewById(R.id.SessionCentreDismiss);
        centreDismiss.setOnClickListener(v -> closeAll());
        handle.setOnClickListener(v -> toggleBoth());
        handle.setOnTouchListener(this::onHandleTouch);
        handle.setTooltipText(getResources().getText(R.string.open_session_menu));
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getContext());
        handleSize = Math.max(48, Math.min(72, prefs.getInt(SIZE, 48)));
        closedOpacity = Math.max(45, Math.min(100, prefs.getInt(OPACITY, 78)));
        applyHandleAppearance();
        fractionX = unit(prefs.getFloat(POS_X, .5f));
        fractionY = unit(prefs.getFloat(POS_Y, 0f));
        migratePosition = !prefs.contains(POS_X) && prefs.contains("session_handle_translation_x");
        if (migratePosition) {
            legacyX = prefs.getFloat("session_handle_translation_x", 0f);
            legacyY = prefs.getFloat("session_handle_translation_y", 0f);
        }
        AppUtils.padForDisplayCutout(this);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int available = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int width = Math.max(0, Math.min(dp(296), available / 3 - dp(8)));
        input.panel.getLayoutParams().width = width;
        session.panel.getLayoutParams().width = width;
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (handle == null || dragged) return;
        if (migratePosition && handle.getWidth() > 0) {
            migratePosition = false;
            if (Float.isFinite(legacyX) && Float.isFinite(legacyY)) {
                handle.setTranslationX(legacyX);
                handle.setY(maxTop() + legacyY);
                clampHandle();
                storeHandle();
            }
        }
        restoreHandle();
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private static float unit(float value) { return Float.isFinite(value) ? Math.max(0f, Math.min(1f, value)) : .5f; }
    private int minLeft() { return getPaddingLeft() + dp(4); }
    private int minTop() { return getPaddingTop() + dp(4); }
    private int maxLeft() { return Math.max(minLeft(), getWidth() - getPaddingRight() - handle.getWidth() - dp(4)); }
    private int maxTop() {
        int bottomGutter = Math.round(18 * getResources().getDisplayMetrics().density);
        return Math.max(minTop(), getHeight() - getPaddingBottom() - handle.getHeight() - bottomGutter);
    }
    private void restoreHandle() {
        handle.setTranslationX(minLeft() + fractionX * (maxLeft() - minLeft()) - handle.getLeft());
        handle.setTranslationY(minTop() + fractionY * (maxTop() - minTop()) - handle.getTop());
    }
    private void storeHandle() {
        fractionX = unit((handle.getX() - minLeft()) / Math.max(1, maxLeft() - minLeft()));
        fractionY = unit((handle.getY() - minTop()) / Math.max(1, maxTop() - minTop()));
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
                .putFloat(POS_X, fractionX).putFloat(POS_Y, fractionY).apply();
    }

    private boolean onHandleTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                view.setPressed(true);
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downTranslationX = view.getTranslationX();
                downTranslationY = view.getTranslationY();
                dragged = false;
                ignoreGesture = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                ignoreGesture = true;
                view.setPressed(false);
                restoreHandle();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (ignoreGesture) return true;
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) dragged = true;
                if (dragged) {
                    view.setTranslationX(downTranslationX + dx);
                    view.setTranslationY(downTranslationY + dy);
                    clampHandle();
                }
                return true;
            case MotionEvent.ACTION_UP:
                view.setPressed(false);
                if (ignoreGesture) {
                    dragged = false;
                    return true;
                }
                if (dragged) {
                    storeHandle();
                    dragged = false;
                } else {
                    view.performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                view.setPressed(false);
                dragged = false;
                restoreHandle();
                return true;
        }
        return true;
    }

    private void clampHandle() {
        if (handle == null || getWidth() == 0 || getHeight() == 0) return;
        handle.setX(Math.max(minLeft(), Math.min(maxLeft(), handle.getX())));
        handle.setY(Math.max(minTop(), Math.min(maxTop(), handle.getY())));
    }

    public int getHandleSize() { return handleSize; }
    public int getHandleOpacity() { return closedOpacity; }

    public void setHandleSize(int value) {
        handleSize = Math.max(48, Math.min(72, value));
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit().putInt(SIZE, handleSize).apply();
        applyHandleAppearance();
        syncHandleState();
    }

    public void setHandleOpacity(int value) {
        closedOpacity = Math.max(45, Math.min(100, value));
        PreferenceManager.getDefaultSharedPreferences(getContext()).edit().putInt(OPACITY, closedOpacity).apply();
        syncHandleState();
    }

    public void resetHandlePosition() {
        fractionX = .5f;
        fractionY = 0f;
        restoreHandle();
        storeHandle();
    }

    private void applyHandleAppearance() {
        int dp = Math.round(handleSize * getResources().getDisplayMetrics().density);
        android.view.ViewGroup.LayoutParams params = handle.getLayoutParams();
        params.width = dp;
        params.height = dp;
        handle.setLayoutParams(params);
        handle.setAlpha(closedOpacity / 100f);
    }

    public void setOnOpen(Runnable callback) { onOpen = callback; }
    public void openInput() { if (isShown()) setBothOpen(true); }
    public boolean hasOpenPanel() { return input.open || session.open; }
    public boolean isClosingPanels() { return closing; }
    public void closeInput() { closeAll(); }
    public void closeSession() { closeAll(); }
    public void closeAll() { setBothOpen(false); }

    private void toggleBoth() { setBothOpen(!hasOpenPanel()); }

    private void syncHandleState() {
        if (handle == null) return;
        boolean open = hasOpenPanel();
        handle.setActivated(open);
        handle.setImageResource(open ? R.drawable.session_handle_close : R.drawable.premium_handle_glyph);
        handle.setAlpha(open ? Math.min(1f, closedOpacity / 100f + .22f) : closedOpacity / 100f);
        handle.setContentDescription(getResources().getText(open
                ? R.string.close_session_menu : R.string.open_session_menu));
        handle.setTooltipText(handle.getContentDescription());
    }
    private void setBothOpen(boolean open) {
        if (closing || open == hasOpenPanel()) return;
        long duration = WorkspaceMotion.duration(getContext(), open ? 230 : 190);
        if (open) {
            centreDismiss.setAlpha(duration == 0 ? 1f : 0f);
            centreDismiss.setVisibility(VISIBLE);
            if (duration != 0) centreDismiss.animate().alpha(1f).setDuration(duration).start();
            if (onOpen != null) onOpen.run();
        } else {
            closing = true;
            edgesClosing = 2;
            if (centreDismiss.hasFocus()) handle.requestFocus();
            centreDismiss.animate().cancel();
            if (duration != 0) centreDismiss.animate().alpha(0f).setDuration(duration).start();
            centreDismiss.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        input.setOpen(open, duration);
        session.setOpen(open, duration);
        if (open) centreDismiss.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        syncHandleState();
    }

    private void edgeClosed() {
        if (closing && --edgesClosing == 0) {
            centreDismiss.animate().cancel();
            centreDismiss.setVisibility(GONE);
            closing = false;
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (closing) {
            input.panel.animate().cancel();
            session.panel.animate().cancel();
            input.panel.setVisibility(INVISIBLE);
            session.panel.setVisibility(INVISIBLE);
            edgesClosing = 1;
            edgeClosed();
        }
        super.onDetachedFromWindow();
    }

    public boolean coversPoint(float x, float y) {
        return isShown() && (covers(input.panel, x, y) || covers(session.panel, x, y) || covers(centreDismiss, x, y) || covers(handle, x, y));
    }

    private boolean covers(View view, float x, float y) {
        if (view.getVisibility() != VISIBLE) return false;
        view.getLocationOnScreen(location);
        return x >= location[0] && x < location[0] + view.getWidth()
                && y >= location[1] && y < location[1] + view.getHeight();
    }

    private final class Edge {
        final View panel;
        final int direction;
        boolean open;

        Edge(int panelId, int direction) {
            panel = findViewById(panelId);
            this.direction = direction;
        }

        void setOpen(boolean value, long duration) {
            if (open == value) return;
            open = value;
            panel.animate().cancel();
            float outside = direction * dp(28);
            if (value) {
                if (panel.getVisibility() != VISIBLE) {
                    panel.setTranslationX(outside);
                    panel.setAlpha(0f);
                }
                panel.setVisibility(VISIBLE);
            }
            if (!value && panel.hasFocus()) handle.requestFocus();
            panel.setImportantForAccessibility(value ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if (duration == 0) {
                panel.setAlpha(value ? 1f : 0f);
                panel.setTranslationX(value ? 0f : outside);
                panel.setVisibility(value ? VISIBLE : INVISIBLE);
                if (!value) edgeClosed();
                return;
            }
            panel.animate().alpha(value ? 1f : 0f).translationX(value ? 0 : outside).setDuration(duration)
                    .setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
                        if (!value) {
                            panel.setVisibility(INVISIBLE);
                            edgeClosed();
                        }
                    }).start();
        }
    }
}
