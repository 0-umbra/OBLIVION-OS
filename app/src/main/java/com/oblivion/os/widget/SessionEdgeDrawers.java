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
 * A single movable handle controls two non-modal edge panels. The centre of
 * the guest surface remains unobstructed while the panels are open.
 */
public final class SessionEdgeDrawers extends FrameLayout {
    private Edge input, session;
    private ImageButton handle;
    private Runnable onOpen;
    private final int[] location = new int[2];
    private float downRawX, downRawY, downTranslationX, downTranslationY;
    private boolean dragged;
    private final int touchSlop;

    public SessionEdgeDrawers(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        input = new Edge(R.id.NavigationView, -1,
                R.string.show_input_drawer, R.string.hide_input_drawer);
        session = new Edge(R.id.SessionActions, 1,
                R.string.show_session_drawer, R.string.hide_session_drawer);
        handle = findViewById(R.id.ToggleSessionMenu);
        handle.setOnClickListener(v -> toggleBoth());
        handle.setOnTouchListener(this::onHandleTouch);
        handle.setTooltipText(getResources().getText(R.string.open_session_menu));
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getContext());
        handle.setTranslationX(prefs.getFloat("session_handle_translation_x", 0f));
        handle.setTranslationY(prefs.getFloat("session_handle_translation_y", 0f));
        AppUtils.padForDisplayCutout(this);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int available = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int width = Math.min(Math.round(280 * getResources().getDisplayMetrics().density), available * 3 / 8);
        input.panel.getLayoutParams().width = width;
        session.panel.getLayoutParams().width = width;
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (handle != null) post(this::clampHandle);
    }

    private boolean onHandleTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downTranslationX = view.getTranslationX();
                downTranslationY = view.getTranslationY();
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE:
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
                if (dragged) {
                    PreferenceManager.getDefaultSharedPreferences(getContext()).edit()
                            .putFloat("session_handle_translation_x", view.getTranslationX())
                            .putFloat("session_handle_translation_y", view.getTranslationY()).apply();
                } else {
                    view.performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                return true;
        }
        return true;
    }

    private void clampHandle() {
        if (handle == null || getWidth() == 0 || getHeight() == 0) return;
        float halfW = handle.getWidth() / 2f;
        float halfH = handle.getHeight() / 2f;
        float x = handle.getTranslationX();
        float y = handle.getTranslationY();
        float maxX = Math.max(0, getWidth() / 2f - halfW - getPaddingRight());
        float minX = -Math.max(0, getWidth() / 2f - halfW - getPaddingLeft());
        float maxY = Math.max(0, getHeight() / 2f - halfH - getPaddingBottom());
        float minY = -Math.max(0, getHeight() / 2f - halfH - getPaddingTop());
        handle.setTranslationX(Math.max(minX, Math.min(maxX, x)));
        handle.setTranslationY(Math.max(minY, Math.min(maxY, y)));
    }

    public void setOnOpen(Runnable callback) { onOpen = callback; }
    public void openInput() { if (isShown()) setBothOpen(true); }
    public boolean hasOpenPanel() { return input.open || session.open; }
    public void closeInput() { input.setOpen(false); syncHandleState(); }
    public void closeSession() { session.setOpen(false); syncHandleState(); }
    public void closeAll() { input.setOpen(false); session.setOpen(false); syncHandleState(); }

    private void toggleBoth() { setBothOpen(!hasOpenPanel()); }

    private void syncHandleState() {
        if (handle == null) return;
        boolean open = hasOpenPanel();
        handle.setActivated(open);
        handle.setAlpha(open ? 1f : .78f);
        handle.setContentDescription(getResources().getText(open
                ? R.string.close_session_menu : R.string.open_session_menu));
    }
    private void setBothOpen(boolean open) {
        if (open && onOpen != null) onOpen.run();
        input.setOpen(open);
        session.setOpen(open);
        handle.setActivated(open);
        handle.setAlpha(open ? 1f : .78f);
        handle.setContentDescription(getResources().getText(open
                ? R.string.close_session_menu : R.string.open_session_menu));
    }

    public boolean coversPoint(float x, float y) {
        return isShown() && (covers(input.panel, x, y) || covers(session.panel, x, y) || covers(handle, x, y));
    }

    private boolean covers(View view, float x, float y) {
        if (view.getVisibility() != VISIBLE) return false;
        view.getLocationOnScreen(location);
        return x >= location[0] && x < location[0] + view.getWidth()
                && y >= location[1] && y < location[1] + view.getHeight();
    }

    private final class Edge {
        final View panel;
        final int direction, openDescription, closeDescription;
        boolean open;

        Edge(int panelId, int direction, int openDescription, int closeDescription) {
            panel = findViewById(panelId);
            this.direction = direction;
            this.openDescription = openDescription;
            this.closeDescription = closeDescription;
        }

        void setOpen(boolean value) {
            if (open == value) return;
            open = value;
            panel.animate().cancel();
            float outside = direction * (panel.getWidth() + (direction < 0 ? getPaddingLeft() : getPaddingRight()));
            if (value) {
                if (panel.getVisibility() != VISIBLE) {
                    panel.setTranslationX(outside);
                    panel.setAlpha(0f);
                }
                panel.setVisibility(VISIBLE);
            }
            long duration = WorkspaceMotion.enabled(getContext()) ? (value ? 280 : 210) : 0;
            panel.animate().alpha(value ? 1f : 0f).translationX(value ? 0 : outside).setDuration(duration)
                    .setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
                        if (!open) panel.setVisibility(INVISIBLE);
                    }).start();
        }
    }
}
