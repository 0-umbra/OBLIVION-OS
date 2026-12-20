package com.oblivion.os.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import com.oblivion.os.R;
import com.oblivion.os.core.WorkspaceMotion;

/** A bounded pair of shimmer passes; the static track works with reduced motion. */
public class WorkspaceLoadingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix offset = new Matrix();
    private final int track;
    private final LinearGradient glint;
    private ValueAnimator animation;
    private float progress;

    public WorkspaceLoadingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        TypedValue color = new TypedValue();
        context.getTheme().resolveAttribute(R.attr.colorElevatedSurface, color, true);
        track = color.data;
        context.getTheme().resolveAttribute(R.attr.colorSecondaryAccent, color, true);
        glint = new LinearGradient(0, 0, 180 * getResources().getDisplayMetrics().density, 0,
                new int[]{track, color.data, track}, null, Shader.TileMode.CLAMP);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() != VISIBLE || !WorkspaceMotion.enabled(getContext())) return;
        animation = ValueAnimator.ofFloat(0, 1);
        animation.setDuration(525);
        animation.setRepeatCount(1);
        animation.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animation.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        float radius = getHeight() / 2f;
        paint.setColor(track);
        if (animation != null && animation.isRunning()) {
            offset.setTranslate(-200 + (getWidth() + 200) * progress, 0);
            glint.setLocalMatrix(offset);
            paint.setShader(glint);
        } else paint.setShader(null);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
    }

    public void finish() {
        if (animation != null) animation.cancel();
        setVisibility(GONE);
    }

    @Override protected void onDetachedFromWindow() {
        if (animation != null) animation.cancel();
        super.onDetachedFromWindow();
    }
}
