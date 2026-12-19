package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;

/** Non-modal edge panels: the free part of the guest surface keeps receiving input. */
public final class SessionEdgeDrawers extends FrameLayout {
    private Edge input, session;
    private Runnable onOpen;
    private final int[] location = new int[2];

    public SessionEdgeDrawers(Context context, AttributeSet attrs) { super(context, attrs); }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        input = new Edge(R.id.NavigationView, R.id.ToggleInputDrawer, -1,
                R.string.show_input_drawer, R.string.hide_input_drawer, R.drawable.icon_input_controls);
        session = new Edge(R.id.SessionActions, R.id.ToggleSessionDrawer, 1,
                R.string.show_session_drawer, R.string.hide_session_drawer, R.drawable.icon_task_manager);
        AppUtils.padForDisplayCutout(this);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int available = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        // Keep at least a quarter of the safe viewport free even with both open.
        int width = Math.min(Math.round(280 * getResources().getDisplayMetrics().density), available * 3 / 8);
        input.panel.getLayoutParams().width = width;
        session.panel.getLayoutParams().width = width;
        super.onMeasure(widthSpec, heightSpec);
    }

    public void setOnOpen(Runnable callback) { onOpen = callback; }
    public void openInput() { if (isShown()) input.setOpen(true); }
    public boolean hasOpenPanel() { return input.open || session.open; }
    public void closeInput() { input.setOpen(false); }
    public void closeSession() { session.setOpen(false); }
    public void closeAll() { closeInput(); closeSession(); }

    public boolean coversPoint(float x, float y) {
        return isShown() && (covers(input.panel, x, y) || covers(session.panel, x, y)
                || covers(input.toggle, x, y) || covers(session.toggle, x, y));
    }

    private boolean covers(View view, float x, float y) {
        if (view.getVisibility() != VISIBLE) return false;
        view.getLocationOnScreen(location);
        return x >= location[0] && x < location[0] + view.getWidth()
                && y >= location[1] && y < location[1] + view.getHeight();
    }

    private final class Edge {
        final View panel;
        final ImageButton toggle;
        final int direction, openDescription, closeDescription, icon;
        boolean open;

        Edge(int panelId, int toggleId, int direction, int openDescription, int closeDescription, int icon) {
            panel = findViewById(panelId);
            toggle = findViewById(toggleId);
            this.direction = direction;
            this.openDescription = openDescription;
            this.closeDescription = closeDescription;
            this.icon = icon;
            toggle.setTooltipText(getResources().getText(openDescription));
            toggle.setOnClickListener(ignored -> setOpen(!open));
        }

        void setOpen(boolean value) {
            if (open == value) return;
            open = value;
            panel.animate().cancel();
            toggle.setActivated(value);
            toggle.setImageResource(value ? R.drawable.icon_action_bar_back : icon);
            toggle.setScaleX(value && direction > 0 ? -1 : 1);
            toggle.setContentDescription(getResources().getText(value ? closeDescription : openDescription));
            toggle.setTooltipText(toggle.getContentDescription());
            float outside = direction * (panel.getWidth() + (direction < 0 ? getPaddingLeft() : getPaddingRight()));
            if (value) {
                if (onOpen != null) onOpen.run();
                if (panel.getVisibility() != VISIBLE) panel.setTranslationX(outside);
                panel.setVisibility(VISIBLE);
            } else if (panel.hasFocus()) toggle.requestFocus();
            panel.animate().translationX(value ? 0 : outside).setDuration(value ? 230 : 190)
                    .setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
                        if (!open) panel.setVisibility(INVISIBLE);
                    }).start();
        }
    }
}
