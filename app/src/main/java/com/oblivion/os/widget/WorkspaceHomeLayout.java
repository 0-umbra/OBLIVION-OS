package com.oblivion.os.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import com.oblivion.os.R;

/** Uses the safe content width, not device orientation, to switch between split and stacked modes. */
public final class WorkspaceHomeLayout extends LinearLayout {
    public WorkspaceHomeLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        final int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        final int height = Math.max(0, MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom());
        final float density = getResources().getDisplayMetrics().density;
        final boolean split = width >= 410 * density && width >= height * .87f;
        if (getOrientation() != (split ? HORIZONTAL : VERTICAL)) setOrientation(split ? HORIZONTAL : VERTICAL);
        View stage = findViewById(R.id.StationWallpaperStage);
        View console = findViewById(R.id.LaunchConsole);
        View caption = findViewById(R.id.StationIdentity);
        LayoutParams art = (LayoutParams)stage.getLayoutParams();
        LayoutParams work = (LayoutParams)console.getLayoutParams();
        art.width = split ? 0 : LayoutParams.MATCH_PARENT;
        art.height = split ? LayoutParams.MATCH_PARENT : Math.min(Math.round(height * .43f), Math.max(0, height - Math.round(220 * density)));
        art.weight = split ? 1f : 0f;
        work.width = split ? Math.min(Math.max(Math.round(width * .47f), Math.round(208 * density)), Math.round(480 * density)) : LayoutParams.MATCH_PARENT;
        work.height = split ? LayoutParams.MATCH_PARENT : 0;
        work.weight = split ? 0f : 1f;
        caption.setVisibility(!split && art.height < 76 * density ? GONE : VISIBLE);
        super.onMeasure(widthSpec, heightSpec);
    }
}
