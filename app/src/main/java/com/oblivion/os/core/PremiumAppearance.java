package com.oblivion.os.core;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import androidx.appcompat.content.res.AppCompatResources;
import com.oblivion.os.MainActivity;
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
        int defaultValue = PALETTE.equals(key) ? 14 : 0;
        int value = PreferenceManager.getDefaultSharedPreferences(context).getInt(key, defaultValue);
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
                .getInt("app_theme", SettingsFragment.APP_THEME_DEFAULT) == SettingsFragment.APP_THEME_DARK;
        applyPalette(context, selection(context, PALETTE, R.array.premium_palette_names), dark);
        int mark = resource(context, R.array.premium_mark_styles,
                selection(context, MARK, R.array.premium_mark_names));
        if (mark != 0) context.getTheme().applyStyle(mark, true);
    }
    public static boolean canPin(Context context) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        return manager != null && manager.isRequestPinShortcutSupported();
    }

    /** Ask the launcher to add an optional branded shortcut; never change activity aliases. */
    public static boolean pin(Context context, int mark) {
        if (!canPin(context)) return false;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        Drawable glyph = AppCompatResources.getDrawable(context, resource(context, R.array.premium_marks, mark));
        if (manager == null || glyph == null) return false;
        Bitmap bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.rgb(40, 42, 45));
        canvas.drawRoundRect(1, 1, 143, 143, 28, 28, fill);
        glyph = glyph.mutate();
        glyph.setBounds(33, 33, 111, 111);
        if (mark != 0) glyph.setTint(0xffe5c38c);
        glyph.draw(canvas);
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(context, MainActivity.class);
        ShortcutInfo shortcut = new ShortcutInfo.Builder(context, "oblivion-brand-" + mark)
                .setShortLabel(context.getString(R.string.app_name))
                .setIcon(Icon.createWithBitmap(bitmap)).setIntent(intent).build();
        return manager.requestPinShortcut(shortcut, null);
    }
}
