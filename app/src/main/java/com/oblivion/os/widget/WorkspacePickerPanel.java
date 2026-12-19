package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** The list scrolls rather than pushing the launch controls beyond the safe viewport. */
public final class WorkspacePickerPanel extends FrameLayout {
    private int heightLimit = Integer.MAX_VALUE;

    public WorkspacePickerPanel(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setHeightLimit(int pixels) {
        if (heightLimit == pixels) return;
        heightLimit = pixels;
        requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int cap = Math.min(heightLimit, MeasureSpec.getSize(heightSpec));
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
    }
}
