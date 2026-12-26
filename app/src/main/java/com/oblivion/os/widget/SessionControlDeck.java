package com.oblivion.os.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatButton;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.widget.TextViewCompat;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.WorkspaceMotion;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Fixed control tabs and an independent session instrument panel. No guest input is sent here. */
public final class SessionControlDeck {
    private final Context context;
    private final LinearLayout[] pages = new LinearLayout[3];
    private final ScrollView[] viewports = new ScrollView[3];
    private final AppCompatButton[] tabs = new AppCompatButton[3];
    private final LinearLayout actions;
    private int selected;

    public SessionControlDeck(LinearLayout left, LinearLayout right) {
        context = left.getContext();
        LinearLayout tabBar = new LinearLayout(context);
        tabBar.setBackgroundResource(R.drawable.toolbox_surface);
        left.addView(tabBar, new LinearLayout.LayoutParams(-1, dp(52)));
        int[] names = {R.string.deck_input, R.string.deck_mouse, R.string.deck_gestures};
        int[] icons = {R.drawable.ic_workspace_inputs, R.drawable.ic_workspace_settings, R.drawable.ic_workspace_hand};
        int[] ids = {R.id.DeckTabInput, R.id.DeckTabMouse, R.id.DeckTabGestures};
        for (int i = 0; i < pages.length; i++) {
            final int index = i;
            AppCompatButton tab = new AppCompatButton(context);
            tab.setId(ids[i]);
            tab.setText(names[i]);
            tab.setTextSize(11);
            tab.setTextColor(androidx.core.content.ContextCompat.getColorStateList(context, R.color.workspace_nav_text));
            tab.setAllCaps(false);
            tab.setMinWidth(0);
            tab.setMinimumWidth(0);
            tab.setPadding(0, dp(4), 0, dp(3));
            tab.setGravity(Gravity.CENTER);
            tab.setBackgroundResource(R.drawable.session_deck_tab);
            tab.setCompoundDrawablesWithIntrinsicBounds(0, icons[i], 0, 0);
            TextViewCompat.setCompoundDrawableTintList(tab, androidx.core.content.ContextCompat.getColorStateList(context, R.color.workspace_nav_text));
            tab.setOnClickListener(v -> select(index));
            tabBar.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
            tabs[i] = tab;
            viewports[i] = viewport(left, R.id.DeckInputScroll);
            pages[i] = contents(viewports[i]);
        }
        select(0);
        TextView title = label(16, R.attr.colorPrimaryText);
        title.setText(R.string.deck_session);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPaddingRelative(dp(14), 0, dp(12), 0);
        title.setBackgroundResource(R.drawable.toolbox_surface);
        title.setAccessibilityHeading(true);
        right.addView(title, new LinearLayout.LayoutParams(-1, dp(52)));
        actions = contents(viewport(right, R.id.DeckSessionScroll));
        GlassForeground.install(left);
        GlassForeground.install(right);
    }

    private void select(int page) {
        boolean changed = selected != page;
        selected = page;
        for (int i = 0; i < pages.length; i++) {
            tabs[i].setSelected(i == page);
            viewports[i].setVisibility(i == page ? View.VISIBLE : View.GONE);
        }
        if (changed) WorkspaceMotion.reveal(viewports[page]);
    }

    public LinearLayout input() { return pages[0]; }
    public LinearLayout mouse() { return pages[1]; }
    public LinearLayout gestures() { return pages[2]; }
    public LinearLayout session() { return actions; }

    private ScrollView viewport(LinearLayout host, int id) {
        ScrollView scroll = new ScrollView(context);
        scroll.setId(id);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        host.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return scroll;
    }

    private LinearLayout contents(ScrollView host) {
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPaddingRelative(dp(8), dp(5), dp(8), dp(10));
        host.addView(body, new ScrollView.LayoutParams(-1, -2));
        return body;
    }

    public void section(LinearLayout pane, int title) {
        View rule = new View(context);
        rule.setBackgroundColor(color(R.attr.colorOutline));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.topMargin = dp(6);
        pane.addView(rule, params);
        TextView titleView = note(pane, View.NO_ID, context.getText(title));
        titleView.setAccessibilityHeading(true);
        titleView.setTextSize(11);
        titleView.setTextColor(color(R.attr.colorSecondaryAccent));
        titleView.setLetterSpacing(.08f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    }

    public TextView note(LinearLayout pane, int id, CharSequence text) {
        TextView value = label(12, R.attr.colorSecondaryText);
        value.setId(id);
        value.setText(text);
        value.setPaddingRelative(dp(7), dp(7), dp(7), dp(6));
        pane.addView(value, new LinearLayout.LayoutParams(-1, -2));
        return value;
    }

    public AppCompatButton action(LinearLayout pane, int id, int title, int icon, Runnable run) {
        AppCompatButton button = new AppCompatButton(context);
        button.setId(id);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTextColor(color(R.attr.colorPrimaryText));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setPaddingRelative(dp(9), dp(4), dp(6), dp(4));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setBackgroundResource(R.drawable.station_selector);
        if (icon != 0) {
            android.graphics.drawable.Drawable glyph = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, icon);
            if (glyph != null) {
                glyph = glyph.mutate();
                glyph.setBounds(0, 0, dp(18), dp(18));
                glyph.setTint(color(R.attr.colorSecondaryAccent));
                button.setCompoundDrawablesRelative(glyph, null, null, null);
            }
        }
        button.setCompoundDrawablePadding(dp(8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(4);
        pane.addView(button, params);
        button.setOnClickListener(v -> run.run());
        return button;
    }

    public SwitchCompat toggle(LinearLayout pane, int id, int title) {
        SwitchCompat toggle = new SwitchCompat(context);
        toggle.setId(id);
        toggle.setText(title);
        toggle.setTextColor(color(R.attr.colorPrimaryText));
        toggle.setTextSize(13);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setMinHeight(dp(48));
        toggle.setPaddingRelative(dp(7), dp(5), dp(6), dp(5));
        toggle.setSwitchPadding(dp(6));
        pane.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        return toggle;
    }

    public android.widget.SeekBar slider(LinearLayout pane, int id, int low, int high, int step,
                                        int initial, IntFunction<String> title, IntConsumer change) {
        TextView value = note(pane, View.NO_ID, title.apply(initial));
        value.setLabelFor(id);
        android.widget.SeekBar seek = new android.widget.SeekBar(context);
        seek.setId(id);
        seek.setMax((high - low) / step);
        seek.setProgress(Math.round((initial - low) / (float) step));
        seek.setKeyProgressIncrement(1);
        seek.setContentDescription(title.apply(initial));
        seek.setMinimumHeight(dp(48));
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) { }
            @Override public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean user) {
                int now = low + step * progress;
                value.setText(title.apply(now));
                seek.setContentDescription(title.apply(now));
                if (user) change.accept(now);
            }
        });
        pane.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
        return seek;
    }

    private TextView label(int size, int attr) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTextColor(color(attr));
        return view;
    }

    private int color(int attr) { return AppUtils.getThemeColor(context, attr); }
    private int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
}
