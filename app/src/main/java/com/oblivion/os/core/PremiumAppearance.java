package com.oblivion.os.core;

import android.content.Context;
import android.content.res.TypedArray;
import androidx.preference.PreferenceManager;
import com.oblivion.os.R;
import com.oblivion.os.SettingsFragment;

/** Indices are append-only: these are stored independently of the light/dark preference. */
public final class PremiumAppearance {
    public static final String PALETTE = "workspace_palette";
    public static final String MARK = "workspace_brand_mark";
    private PremiumAppearance() {}

    public static int selection(Context context, String key, int names) {
        int value = PreferenceManager.getDefaultSharedPreferences(context).getInt(key, 0);
        return value >= 0 && value < context.getResources().getStringArray(names).length ? value : 0;
    }

    public static int resource(Context context, int array, int index) {
        TypedArray items = context.getResources().obtainTypedArray(array);
        try { return items.getResourceId(index, 0); }
        finally { items.recycle(); }
    }

    public static void applyPalette(Context context, int index, boolean dark) {
        // Carbon & Platinum retains the established light and dark resources.
        if (index == 0) return;
        int style = resource(context, dark ? R.array.premium_palettes_dark : R.array.premium_palettes_light, index);
        if (style != 0) context.getTheme().applyStyle(style, true);
    }

    public static void apply(Context context) {
        boolean dark = PreferenceManager.getDefaultSharedPreferences(context)
                .getInt("app_theme", SettingsFragment.APP_THEME_LIGHT) == SettingsFragment.APP_THEME_DARK;
        applyPalette(context, selection(context, PALETTE, R.array.premium_palette_names), dark);
        int mark = resource(context, R.array.premium_mark_styles,
                selection(context, MARK, R.array.premium_mark_names));
        if (mark != 0) context.getTheme().applyStyle(mark, true);
    }
}
