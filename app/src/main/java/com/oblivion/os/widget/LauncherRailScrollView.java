package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;

import android.widget.ScrollView;

import com.oblivion.os.R;

/** Use two columns on short displays without reducing navigation touch targets. */
public final class LauncherRailScrollView extends ScrollView {
    public LauncherRailScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        LauncherRailItems grid = (LauncherRailItems)getChildAt(0);
        float density = getResources().getDisplayMetrics().density;
        int available = MeasureSpec.getSize(heightSpec);
        int touch = getResources().getDimensionPixelSize(R.dimen.minimum_touch_target);
        int preferredHeight = grid.getChildCount() * touch + grid.getPaddingTop() + grid.getPaddingBottom();
        boolean compact = MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED && available < preferredHeight;
        int columns = compact ? 2 : 1;
        grid.setColumnsForMeasure(columns);
        int width = Math.round((compact ? 142 : 82) * density);
        super.onMeasure(MeasureSpec.makeMeasureSpec(resolveSize(width, widthSpec), MeasureSpec.EXACTLY), heightSpec);
    }
}
