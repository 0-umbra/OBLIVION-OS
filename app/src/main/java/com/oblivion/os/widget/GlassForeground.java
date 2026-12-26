package com.oblivion.os.widget;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.text.Layout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.widget.ImageViewCompat;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.ContrastInk;

/** Backs glyphs and small control marks, without tinting their panels or sampling the wallpaper. */
public final class GlassForeground {
    private GlassForeground() {}

    /** Also protects descendants added later by fragments, menus and recycled rows. */
    public static void install(View root) {
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> protectTree(root));
        protectTree(root);
    }

    private static void protectTree(View view) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) protectTree(group.getChildAt(i));
        } else if (view instanceof TextView || view instanceof ImageButton
                || (view instanceof ImageView && view.getWidth() <= 56 * view.getResources().getDisplayMetrics().density
                && view.getHeight() <= 56 * view.getResources().getDisplayMetrics().density)) {
            protect(view);
        }
    }

    private static void protect(View view) {
        Drawable original = view.getBackground();
        if (original instanceof InkBackground) return;
        int start = view.getPaddingStart(), top = view.getPaddingTop();
        int end = view.getPaddingEnd(), bottom = view.getPaddingBottom();
        boolean relative = view.isPaddingRelative();
        int left = view.getPaddingLeft(), right = view.getPaddingRight();
        view.setBackground(new InkBackground(original, new Ink(view)));
        // Preserve geometry and the original outline, ripple, tint and interaction state.
        if (relative) view.setPaddingRelative(start, top, end, bottom);
        else view.setPadding(left, top, right, bottom);
    }

    private static final class InkBackground extends LayerDrawable {
        InkBackground(Drawable original, Ink ink) {
            super(new Drawable[]{original != null ? original : new ColorDrawable(Color.TRANSPARENT), ink});
            setPaddingMode(PADDING_MODE_STACK);
        }
        @Override public void setTintList(ColorStateList tint) { getDrawable(0).setTintList(tint); }
        @Override public void setTintMode(PorterDuff.Mode mode) { getDrawable(0).setTintMode(mode); }
        @Override public void setColorFilter(ColorFilter filter) { getDrawable(0).setColorFilter(filter); }
    }

    private static final class Ink extends Drawable {
        private final View view;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF icon = new RectF();
        private final float dp;
        private final int accent, normal, positive, positiveDisabled;
        private int previousColor, previousBacking;

        Ink(View view) {
            this.view = view;
            dp = view.getResources().getDisplayMetrics().density;
            accent = AppUtils.getThemeColor(view.getContext(), R.attr.colorSecondaryAccent);
            normal = AppUtils.getThemeColor(view.getContext(), R.attr.colorControlNormal);
            ColorStateList action = AppCompatResources.getColorStateList(view.getContext(), R.color.glass_positive_text);
            positive = action.getDefaultColor();
            positiveDisabled = action.getColorForState(new int[0], positive);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public boolean isStateful() { return true; }
        @Override protected boolean onStateChange(int[] state) { return true; }

        private void chip(Canvas c, float left, float top, float right, float bottom, int color) {
            if (right <= left || bottom <= top) return;
            if (previousColor != color || previousBacking == 0) {
                previousColor = color;
                previousBacking = ContrastInk.backing(color);
            }
            paint.setColor(previousBacking);
            c.drawRoundRect(left, top, right, bottom, 3 * dp, 3 * dp, paint);
        }

        @Override public void draw(Canvas canvas) {
            if (view instanceof TextView) drawText(canvas, (TextView)view);
            else if (view instanceof ImageView) drawImage(canvas, (ImageView)view);
        }

        private void drawText(Canvas c, TextView text) {
            Layout layout = text.getLayout();
            int[] state = text.getDrawableState();
            int color = text.getCurrentTextColor();
            if (text.getText().length() == 0 && text.getHint() != null) {
                // EditText builds its own hint layout; use the same text metrics in its single-line area.
                color = text.getCurrentHintTextColor();
                if (text instanceof EditText && text.getLineCount() <= 1 && (text.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) != Gravity.CENTER_HORIZONTAL) {
                    float x = text.getCompoundPaddingLeft();
                    float y = text.getBaseline();
                    float width = text.getPaint().measureText(text.getHint().toString());
                    if (y > 0) chip(c, x-2*dp, y+text.getPaint().ascent(), Math.min(text.getWidth()-text.getCompoundPaddingRight(), x+width+2*dp), y+text.getPaint().descent(), color);
                }
            }
            ColorStateList colors = text.getTextColors();
            boolean solidAction = text.isEnabled() && colors.isStateful() && colors.getDefaultColor() == positive
                    && colors.getColorForState(new int[0], positive) == positiveDisabled;
            if (!solidAction && layout != null && layout.getText().length() != 0) {
                float x = text.getCompoundPaddingLeft() - text.getScrollX();
                float y = text.getBaseline() - layout.getLineBaseline(0) - text.getScrollY();
                for (int i = 0; i < layout.getLineCount(); i++) {
                    float base = y + layout.getLineBaseline(i);
                    if (base + layout.getLineDescent(i) < 0) continue;
                    if (base + layout.getLineAscent(i) > text.getHeight()) break;
                    chip(c, Math.max(0, x+layout.getLineLeft(i)-2*dp), base+layout.getLineAscent(i),
                            Math.min(text.getWidth(), x+layout.getLineRight(i)+2*dp), base+layout.getLineDescent(i), color);
                }
            }
            Drawable[] marks = text.getCompoundDrawables();
            float cy = text.getHeight()/2f;
            ColorStateList iconColors = text.getCompoundDrawableTintList();
            int markColor = iconColors == null ? color : iconColors.getColorForState(state, accent);
            if (marks[0] != null) drawMark(c, marks[0], text.getPaddingLeft(), cy, markColor);
            if (marks[1] != null) {
                Rect b = marks[1].getBounds();
                float w = b.width(), h = b.height();
                float origin = (text.getPaddingLeft()+text.getWidth()-text.getPaddingRight()-w)/2f;
                drawMark(c, marks[1], origin, text.getPaddingTop()+h/2f, markColor);
            }
            if (marks[2] != null) drawMark(c, marks[2], text.getWidth()-text.getPaddingRight()-marks[2].getBounds().width(), cy, markColor);
            if (text instanceof CompoundButton) {
                CompoundButton button = (CompoundButton)text;
                Drawable indicator = button.getButtonDrawable();
                if (indicator != null) {
                    ColorStateList tint = button.getButtonTintList();
                    int ink = tint == null ? (button.isChecked() ? accent : normal) : tint.getColorForState(state, normal);
                    drawMark(c, indicator, button.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                            ? text.getWidth()-indicator.getBounds().width() : 0, cy, ink);
                }
            }
        }

        private void drawMark(Canvas c, Drawable drawable, float x, float cy, int color) {
            Rect b = drawable.getBounds();
            float w = b.width(), h = b.height();
            if (w > 0 && h > 0) chip(c, x-dp, cy-h/2-dp, x+w+dp, cy+h/2+dp, color);
        }

        private void drawImage(Canvas c, ImageView image) {
            Drawable drawable = image.getDrawable();
            if (drawable == null) return;
            icon.set(drawable.getBounds());
            image.getImageMatrix().mapRect(icon);
            if (icon.width() > 56*dp || icon.height() > 56*dp) return;
            icon.offset(image.getPaddingLeft(), image.getPaddingTop());
            ColorStateList tint = ImageViewCompat.getImageTintList(image);
            int color = tint == null ? accent : tint.getColorForState(image.getDrawableState(), accent);
            chip(c, icon.left-dp, icon.top-dp, icon.right+dp, icon.bottom+dp, color);
        }
    }
}
