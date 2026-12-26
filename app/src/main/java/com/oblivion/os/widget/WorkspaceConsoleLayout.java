package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import com.oblivion.os.R;

/** Bounded console: preserves the saved dock position and reserves space for launch controls. */
public final class WorkspaceConsoleLayout extends FrameLayout {
    public WorkspaceConsoleLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        View dock = findViewById(R.id.WorkspaceDockColumn);
        View controls = findViewById(R.id.SelectedPanel);
        WorkspacePickerPanel shelf = findViewById(R.id.ContainerListPanel);
        View empty = findViewById(R.id.EmptyWorkspaceCard);
        int width = Math.max(1, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int height = Math.max(0, MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom());
        float density = getResources().getDisplayMetrics().density;
        int panelWidth = Math.min(width, Math.round(392 * density));
        dock.getLayoutParams().width = panelWidth;
        empty.getLayoutParams().width = Math.max(1, Math.min(panelWidth, width - Math.round(32 * density)));
        if (controls.getVisibility() != GONE) {
            controls.measure(MeasureSpec.makeMeasureSpec(panelWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
            shelf.setHeightLimit(Math.max(0, height - controls.getMeasuredHeight() - dock.getPaddingTop() - dock.getPaddingBottom()));
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
