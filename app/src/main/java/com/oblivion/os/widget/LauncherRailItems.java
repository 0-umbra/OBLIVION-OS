package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** A row-major rail; each row grows if a translated label needs another line. */
public final class LauncherRailItems extends ViewGroup {
    private int columns = 1;

    public LauncherRailItems(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void setColumnsForMeasure(int value) {
        if (columns == value) return;
        columns = value;
        forceLayout();
    }

    private int edge(int column, int width) {
        return column * width / columns;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int totalWidth = MeasureSpec.getSize(widthSpec);
        int width = Math.max(0, totalWidth - getPaddingLeft() - getPaddingRight());
        int height = getPaddingTop() + getPaddingBottom();
        for (int start = 0; start < getChildCount(); start += columns) {
            int row = 0;
            for (int col = 0; col < columns && start + col < getChildCount(); col++) {
                View item = getChildAt(start + col);
                item.measure(MeasureSpec.makeMeasureSpec(edge(col + 1, width) - edge(col, width), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                row = Math.max(row, item.getMeasuredHeight());
            }
            height += row;
        }
        setMeasuredDimension(totalWidth, resolveSize(height, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = Math.max(0, right - left - getPaddingLeft() - getPaddingRight());
        int y = getPaddingTop();
        for (int start = 0; start < getChildCount(); start += columns) {
            int row = 0;
            for (int col = 0; col < columns && start + col < getChildCount(); col++) {
                row = Math.max(row, getChildAt(start + col).getMeasuredHeight());
            }
            for (int col = 0; col < columns && start + col < getChildCount(); col++) {
                View item = getChildAt(start + col);
                int slot = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? columns - 1 - col : col;
                int x = getPaddingLeft() + edge(slot, width);
                // Keep intrinsic item height; center it in rows with longer labels.
                int itemTop = y + (row - item.getMeasuredHeight()) / 2;
                item.layout(x, itemTop, x + item.getMeasuredWidth(), itemTop + item.getMeasuredHeight());
            }
            y += row;
        }
    }
}
