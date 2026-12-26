package com.oblivion.os.core;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Environment;
import android.os.Looper;
import android.text.Html;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.ActionBar;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.tabs.TabLayout;
import com.oblivion.os.R;
import com.oblivion.os.SettingsFragment;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Timer;
import java.util.TimerTask;

public abstract class AppUtils {
    public static final String DIRECTORY_DOWNLOADS = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getPath();
    public static final String INTERNAL_STORAGE = "/data/data/com.oblivion.os/storage";
    private static WeakReference<Toast> globalToastReference = null;

    public static class RestartApplicationOptions {
        public int selectedMenuItemId;
        public int containerId;
        public String startPath;
    }

    public static void keepScreenOn(Activity activity) {
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    public static void restartActivity(Activity activity) {
        Intent intent = activity.getIntent();
        activity.finish();
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
    }

    public static void restartApplication(Context context) {
        restartApplication(context, null);
    }

    public static void restartApplication(Context context, RestartApplicationOptions options) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        Intent mainIntent = Intent.makeRestartActivityTask(intent.getComponent());

        if (options != null) {
            if (options.selectedMenuItemId > 0) mainIntent.putExtra("selected_menu_item_id", options.selectedMenuItemId);
            if (options.containerId > 0) mainIntent.putExtra("container_id", options.containerId);
            if (options.startPath != null) mainIntent.putExtra("start_path", options.startPath);
        }

        context.startActivity(mainIntent);
        Runtime.getRuntime().exit(0);
    }

    public static void toggleKeyboard(View editor) {
        if (editor == null || !editor.hasWindowFocus()) return;
        InputMethodManager imm = (InputMethodManager) editor.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(editor);
        if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) {
            imm.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        } else if (editor.requestFocus()) {
            editor.post(() -> {
                if (editor.isFocused() && editor.hasWindowFocus()) imm.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    /** Sticky-immersive entry point for activities. */
    public static void hideSystemUI(final Activity activity) {
        if (activity != null) hideSystemUI(activity.getWindow());
    }

    /**
     * Sticky-immersive for any window we own (activity, dialog, preloader):
     * system bars and the gesture indicator hide and reappear only as
     * transient overlays on swipe. Standard behaviour, no unsafe workarounds.
     */
    public static void hideSystemUI(final Window window) {
        if (window == null) return;
        final View decorView = window.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams params = window.getAttributes();
            int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            if (params.layoutInDisplayCutoutMode != mode) {
                params.layoutInDisplayCutoutMode = mode;
                window.setAttributes(params);
            }
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window.setNavigationBarDividerColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            applyImmersiveInsets(decorView);
        }
        else {
            applyImmersiveFlags(decorView);
        }
    }

    /** Keep interactive chrome inside the cutout safe region without insetting its backdrop. */
    public static void padForDisplayCutout(View controls) {
        final int left = controls.getPaddingLeft(), top = controls.getPaddingTop();
        final int right = controls.getPaddingRight(), bottom = controls.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(controls, (view, insets) -> {
            Insets cutout = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout());
            view.setPadding(left + cutout.left, top + cutout.top, right + cutout.right, bottom + cutout.bottom);
            return insets; // Transient bars are overlays; their toggles must not move the layout.
        });
        ViewCompat.requestApplyInsets(controls);
    }

    /** Reserve only the system edges not already covered by LauncherChrome cutout padding. */
    public static void padForLauncherActions(View actions) {
        int left = actions.getPaddingLeft(), top = actions.getPaddingTop();
        int right = actions.getPaddingRight(), bottom = actions.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(actions, (view, insets) -> {
            Insets edges = Insets.max(insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()),
                    insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()));
            edges = Insets.max(edges, insets.getInsets(WindowInsetsCompat.Type.ime()));
            Insets cutout = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout());
            view.setPadding(left + Math.max(0, edges.left - cutout.left), top,
                    right + Math.max(0, edges.right - cutout.right),
                    bottom + Math.max(0, edges.bottom - cutout.bottom));
            return insets;
        });
        actions.post(() -> ViewCompat.requestApplyInsets(actions));
    }

    /**
     * Sticky-immersive for a view that lives in a window we cannot reach
     * directly (PopupWindow content). Applies to the view's root window.
     */
    public static void hideSystemUI(final View view) {
        if (view == null) return;
        final View decorView = view.getRootView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) applyImmersiveInsets(decorView);
        else applyImmersiveFlags(decorView);
    }

    private static void applyImmersiveInsets(final View decorView) {
        final WindowInsetsController insetsController = decorView.getWindowInsetsController();
        if (insetsController != null) {
            insetsController.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            insetsController.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private static void applyImmersiveFlags(final View decorView) {
        final int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

        decorView.setSystemUiVisibility(flags);
        decorView.setOnSystemUiVisibilityChangeListener((visibility) -> {
            if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) decorView.setSystemUiVisibility(flags);
        });
    }

    public static boolean isUiThread() {
        return Looper.getMainLooper().getThread() == Thread.currentThread();
    }

    public static int getScreenWidth() {
        return Resources.getSystem().getDisplayMetrics().widthPixels;
    }

    public static int getScreenHeight() {
        return Resources.getSystem().getDisplayMetrics().heightPixels;
    }

    public static int getPreferredDialogWidth(Context context) {
        int orientation = context.getResources().getConfiguration().orientation;
        float scale = orientation == Configuration.ORIENTATION_PORTRAIT ? 0.8f : 0.5f;
        return Math.round(context.getResources().getDisplayMetrics().widthPixels * scale);
    }

    public static Toast showToast(Context context, int textResId) {
        return showToast(context, context.getString(textResId));
    }

    public static Toast showToast(final Context context, final String text) {
        if (!isUiThread()) {
            if (context instanceof Activity) {
                ((Activity)context).runOnUiThread(() -> showToast(context, text));
            }
            return null;
        }

        if (globalToastReference != null) {
            Toast toast = globalToastReference.get();
            if (toast != null) toast.cancel();
            globalToastReference = null;
        }

        View view = LayoutInflater.from(context).inflate(R.layout.custom_toast, null);
        ((TextView)view.findViewById(R.id.TextView)).setText(text);

        Toast toast = new Toast(context);
        toast.setGravity(Gravity.CENTER | Gravity.BOTTOM, 0, 50);
        toast.setDuration(text.length() >= 40 ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        toast.setView(view);
        toast.show();
        globalToastReference = new WeakReference<>(toast);
        return toast;
    }

    public static PopupWindow showPopupWindow(View anchor, View contentView) {
        return showPopupWindow(anchor, contentView, 0, 0);
    }

    public static PopupWindow showPopupWindow(View anchor, View contentView, int width, int height) {
        Context context = anchor.getContext();
        PopupWindow popupWindow = new PopupWindow(context);
        popupWindow.setElevation(UnitUtils.dpToPx(8));
        popupWindow.setBackgroundDrawable(ContextCompat.getDrawable(context, R.drawable.popup_surface));

        if (width == 0 && height == 0) {
            int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            contentView.measure(widthMeasureSpec, heightMeasureSpec);
            popupWindow.setWidth(contentView.getMeasuredWidth());
            popupWindow.setHeight(contentView.getMeasuredHeight());
        }
        else {
            if (width > 0) {
                popupWindow.setWidth((int)UnitUtils.dpToPx(width));
            }
            else popupWindow.setWidth(LinearLayout.LayoutParams.WRAP_CONTENT);

            if (height > 0) {
                popupWindow.setHeight((int)UnitUtils.dpToPx(height));
            }
            else popupWindow.setHeight(LinearLayout.LayoutParams.WRAP_CONTENT);
        }

        popupWindow.setContentView(contentView);
        com.oblivion.os.widget.GlassForeground.install(contentView);
        popupWindow.setFocusable(false);
        popupWindow.setOutsideTouchable(true);

        popupWindow.setClippingEnabled(true);
        popupWindow.showAsDropDown(anchor);

        popupWindow.setFocusable(true);
        popupWindow.update();
        // Keep the gesture indicator hidden while a popup is open.
        hideSystemUI(contentView);
        return popupWindow;
    }

    public static void showHelpBox(Context context, View anchor, int textResId) {
        showHelpBox(context, anchor, context.getString(textResId));
    }

    public static void showHelpBox(Context context, View anchor, String text) {
        int padding = (int)UnitUtils.dpToPx(8);
        TextView textView = new TextView(context);
        textView.setLayoutParams(new ViewGroup.LayoutParams((int)UnitUtils.dpToPx(284), ViewGroup.LayoutParams.WRAP_CONTENT));
        textView.setPadding(padding, padding, padding, padding);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setText(Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY));
        int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        textView.measure(widthMeasureSpec, heightMeasureSpec);
        showPopupWindow(anchor, textView, 300, textView.getMeasuredHeight());
    }

    public static int getVersionCode(Context context) {
        try {
            PackageInfo pInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return pInfo.versionCode;
        }
        catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    public static void observeSoftKeyboardVisibility(View rootView, Callback<Boolean> callback) {
        final boolean[] visible = {false};
        rootView.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            Rect rect = new Rect();
            rootView.getWindowVisibleDisplayFrame(rect);
            int screenHeight = rootView.getRootView().getHeight();
            int keypadHeight = screenHeight - rect.bottom;

            if (keypadHeight > screenHeight * 0.15f) {
                if (!visible[0]) {
                    visible[0] = true;
                    callback.call(true);
                }
            }
            else {
                if (visible[0]) {
                    visible[0] = false;
                    callback.call(false);
                }
            }
        });
    }

    public static boolean setSpinnerSelectionFromValue(Spinner spinner, String value) {
        spinner.setSelection(0, false);
        for (int i = 0; i < spinner.getCount(); i++) {
            if (spinner.getItemAtPosition(i).toString().equalsIgnoreCase(value)) {
                spinner.setSelection(i, false);
                return true;
            }
        }
        return false;
    }

    public static boolean setSpinnerSelectionFromIdentifier(Spinner spinner, String identifier) {
        spinner.setSelection(0, false);
        for (int i = 0; i < spinner.getCount(); i++) {
            if (StringUtils.parseIdentifier(spinner.getItemAtPosition(i)).equalsIgnoreCase(identifier)) {
                spinner.setSelection(i, false);
                return true;
            }
        }
        return false;
    }

    public static boolean setSpinnerSelectionFromNumber(Spinner spinner, String value) {
        spinner.setSelection(0, false);
        for (int i = 0; i < spinner.getCount(); i++) {
            if (StringUtils.parseNumber(spinner.getItemAtPosition(i)).equals(value)) {
                spinner.setSelection(i, false);
                return true;
            }
        }
        return false;
    }

    public static boolean setSpinnerSelectionFromMemorySize(Spinner spinner, String value) {
        spinner.setSelection(0, false);
        for (int i = 0; i < spinner.getCount(); i++) {
            if (StringUtils.parseMemorySize(spinner.getItemAtPosition(i)).equals(value)) {
                spinner.setSelection(i, false);
                return true;
            }
        }
        return false;
    }

    public static void setupTabLayout(final View view, int tabLayoutResId, final int... tabResIds) {
        setupTabLayout(view, tabLayoutResId, null, tabResIds);
    }

    public static void setupTabLayout(final View view, int tabLayoutResId, Callback<Integer> onShowTab, final int... tabResIds) {
        final Callback<Integer> tabSelectedCallback = (position) -> {
            for (int i = 0; i < tabResIds.length; i++) {
                View tabView = view.findViewById(tabResIds[i]);
                int visibility = position == i ? View.VISIBLE : View.GONE;
                tabView.setVisibility(visibility);
                if (visibility == View.VISIBLE && onShowTab != null) onShowTab.call(tabResIds[i]);
            }
        };

        TabLayout tabLayout = view.findViewById(tabLayoutResId);
        tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                tabSelectedCallback.call(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {}

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                tabSelectedCallback.call(tab.getPosition());
            }
        });
        tabLayout.getTabAt(0).select();
    }

    public static void findViewsWithClass(ViewGroup parent, Class viewClass, ArrayList<View> outViews) {
        for (int i = 0, childCount = parent.getChildCount(); i < childCount; i++) {
            View child = parent.getChildAt(i);
            Class _class = child.getClass();
            if (_class == viewClass || _class.getSuperclass() == viewClass) {
                outViews.add(child);
            }
            else if (child instanceof ViewGroup) {
                findViewsWithClass((ViewGroup)child, viewClass, outViews);
            }
        }
    }

    public static void runDelayed(final Runnable callback, long delay) {
        if (callback == null) return;
        (new Timer()).schedule(new TimerTask() {
            @Override
            public void run() {
                callback.run();
            }
        }, delay);
    }

    public static TextView createDebugMsgTextView(Context context) {
        TextView textView = new TextView(context);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.RIGHT | Gravity.BOTTOM;
        int margin = (int)UnitUtils.dpToPx(16);
        int padding = (int)UnitUtils.dpToPx(8);
        params.setMargins(margin, margin, margin, margin);
        textView.setPadding(padding, padding, padding, padding);
        textView.setLayoutParams(params);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setText("DEBUG VERSION");
        textView.setBackgroundColor(0x88ffffff);
        return textView;
    }

    public static int getThemeColor(Context context, int attrId) {
        TypedValue typedValue = new TypedValue();
        context.getTheme().resolveAttribute(attrId, typedValue, true);
        return typedValue.data;
    }

    /**
     * Sets the action-bar home indicator from one of the white PNG assets,
     * tinted to the theme's primary text colour so navigation chrome stays
     * legible on both light and dark surfaces.
     */
    public static void setThemedHomeAsUpIndicator(Context context, ActionBar actionBar, int drawableRes) {
        if (context == null || actionBar == null) return;
        Drawable drawable = ContextCompat.getDrawable(context, drawableRes);
        if (drawable == null) return;
        Drawable wrapped = DrawableCompat.wrap(drawable.mutate());
        DrawableCompat.setTint(wrapped, getThemeColor(context, R.attr.colorPrimaryText));
        actionBar.setHomeAsUpIndicator(wrapped);
    }

    public static void setActivityTheme(Activity activity) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        int appTheme = preferences.getInt("app_theme", SettingsFragment.APP_THEME_DEFAULT);
        if (appTheme == SettingsFragment.APP_THEME_LIGHT) {
            activity.setTheme(R.style.AppThemeLight);
        }
        else if (appTheme == SettingsFragment.APP_THEME_DARK) {
            activity.setTheme(R.style.AppThemeDark);
        }
        PremiumAppearance.apply(activity);
    }
}
