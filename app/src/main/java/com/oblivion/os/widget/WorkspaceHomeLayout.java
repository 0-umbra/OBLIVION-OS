package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import com.oblivion.os.R;

/** Measure the dock against the actual safe viewport before placing it. */
public final class WorkspaceHomeLayout extends FrameLayout {
    public WorkspaceHomeLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        View dock = findViewById(R.id.WorkspaceDockColumn);
        View controls = findViewById(R.id.SelectedPanel);
        WorkspacePickerPanel shelf = findViewById(R.id.ContainerListPanel);
        View emptyCard = findViewById(R.id.EmptyWorkspaceCard);
        int width = Math.max(1, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int height = Math.max(0, MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom());
        float density = getResources().getDisplayMetrics().density;
        int gutter = Math.round(32 * density);
        int maxWidth = Math.round(356 * density);
        View intro = findViewById(R.id.DesktopIntro);
        intro.setVisibility(height / density < 150 ? GONE : VISIBLE);
        int panelWidth = Math.min(maxWidth + gutter, width);
        dock.getLayoutParams().width = panelWidth;
        emptyCard.getLayoutParams().width = Math.min(maxWidth, Math.max(1, width - gutter));
        if (controls.getVisibility() != GONE) {
            int innerWidth = Math.max(0, panelWidth - dock.getPaddingLeft() - dock.getPaddingRight());
            controls.measure(MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
            shelf.setHeightLimit(Math.max(0, height - controls.getMeasuredHeight()
                    - dock.getPaddingTop() - dock.getPaddingBottom()));
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
