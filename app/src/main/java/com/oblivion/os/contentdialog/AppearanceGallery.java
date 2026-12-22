package com.oblivion.os.contentdialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.PremiumAppearance;
import com.oblivion.os.core.WorkspaceMotion;
import java.util.function.IntConsumer;

/** Compact two-column gallery. Changes are staged until Settings is saved. */
public final class AppearanceGallery {
    private AppearanceGallery() {}

    public static void show(Context context, boolean logos, boolean dark, int selected, IntConsumer select) {
        ContentDialog dialog = new ContentDialog(context, R.layout.appearance_gallery);
        dialog.setTitle(logos ? R.string.premium_logos : R.string.premium_themes);
        dialog.enableBackButton();
        dialog.findViewById(R.id.LLBottomBar).setVisibility(View.GONE);
        ScrollView scroll = dialog.findViewById(R.id.AppearanceScroll);
        LinearLayout grid = dialog.findViewById(R.id.AppearanceGrid);
        String[] names = context.getResources().getStringArray(logos ? R.array.premium_mark_names : R.array.premium_palette_names);
        // Use a bounded body inside the centered fullscreen dialog, without resizing its title or footer.
        scroll.getLayoutParams().width = Math.min(dp(context, 570),
                Math.max(dp(context,120), context.getResources().getDisplayMetrics().widthPixels - dp(context, 84)));
        scroll.getLayoutParams().height = Math.min(dp(context, 420),
                Math.max(dp(context, 92), context.getResources().getDisplayMetrics().heightPixels - dp(context, 136)));
        int columns = scroll.getLayoutParams().width >= dp(context, 432) ? 3 : 2;
        LinearLayout row = null;
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            if (i % columns == 0) {
                row = new LinearLayout(context);
                grid.addView(row, new LinearLayout.LayoutParams(-1,-2));
            }
            ContextThemeWrapper preview = new ContextThemeWrapper(context, dark ? R.style.AppThemeDark : R.style.AppThemeLight);
            if (!logos && i != 0) PremiumAppearance.applyPalette(preview, i, dark);
            int bg = color(preview, R.attr.colorSecondarySurface), ink = color(preview, R.attr.colorPrimaryText);
            int accent = color(preview, R.attr.colorAccent), rim = color(preview, i == selected ? R.attr.colorSecondaryAccent : R.attr.colorOutline);
            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setMinimumHeight(dp(context, 94));
            tile.setPadding(dp(context, 6), dp(context,8), dp(context,6), dp(context,8));
            tile.setBackground(surface(context, bg, rim, i == selected ? 2 : 1));
            tile.setSelected(i == selected);
            tile.setClickable(true);
            tile.setFocusable(true);
            tile.setContentDescription(names[i]);
            tile.setTooltipText(context.getString(logos ? R.string.premium_choose_mark : R.string.premium_choose_theme, names[i]));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
            params.setMargins(dp(context,4),dp(context,4),dp(context,4),dp(context,4));
            row.addView(tile, params);
            if (logos) {
                ImageView image = new ImageView(preview);
                image.setImageResource(PremiumAppearance.resource(context, R.array.premium_marks, i));
                if (i != 0) image.setImageTintList(ColorStateList.valueOf(color(preview, R.attr.colorSecondaryAccent)));
                image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                tile.addView(image, new LinearLayout.LayoutParams(dp(context,42),dp(context,42)));
            } else {
                View previewStrip = new View(context);
                GradientDrawable band = new GradientDrawable(GradientDrawable.Orientation.BL_TR,
                    new int[]{color(preview,R.attr.colorPrimarySurface), color(preview,R.attr.colorElevatedSurface), accent});
                band.setCornerRadius(dp(context, 5));
                previewStrip.setBackground(band);
                LinearLayout.LayoutParams strip = new LinearLayout.LayoutParams(-1,dp(context,24));
                strip.bottomMargin = dp(context,6);
                tile.addView(previewStrip, strip);
                LinearLayout swatches = new LinearLayout(context);
                for (int sample : new int[]{color(preview,R.attr.colorPrimarySurface),color(preview,R.attr.colorElevatedSurface),accent,ink}) {
                    View chip = new View(context);
                    chip.setBackground(surface(context,sample,rim,1));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(context,18),dp(context,16));
                    lp.setMargins(dp(context,2),0,dp(context,2),0);
                    swatches.addView(chip,lp);
                }
                tile.addView(swatches);
            }
            TextView label = new TextView(context);
            label.setText(names[i]);
            label.setTextColor(ink);
            label.setTextSize(13);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0,dp(context,4),0,0);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(label, new LinearLayout.LayoutParams(-1,-2));
            tile.setOnClickListener(v -> { dialog.dismiss(); select.accept(index); });
            WorkspaceMotion.press(tile);
        }
        int missing = (columns - names.length % columns) % columns;
        for (int i = 0; i < missing && row != null; i++) row.addView(new View(context), new LinearLayout.LayoutParams(0,1,1));
        dialog.show();
    }

    private static int dp(Context context, int dp) { return Math.round(dp*context.getResources().getDisplayMetrics().density); }
    private static int color(Context context, int attr) { return AppUtils.getThemeColor(context, attr); }
    private static GradientDrawable surface(Context context, int fill, int rim, int width) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(context, 8));
        shape.setStroke(dp(context, width), rim);
        return shape;
    }
}
