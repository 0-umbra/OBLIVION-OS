package com.oblivion.os;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.Menu;
import android.view.View;

import androidx.annotation.IntRange;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.oblivion.os.core.HomeWallpaperStore;
import com.oblivion.os.widget.WallpaperView;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.LocaleHelper;
import com.oblivion.os.core.WorkspaceMotion;
import com.oblivion.os.core.PremiumAppearance;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.xenvironment.RootFSInstaller;

public class MainActivity extends AppCompatActivity {
    public static final boolean DEBUG_MODE = false; // FIXME change to false
    public static final @IntRange(from = 1, to = 19) byte CONTAINER_PATTERN_COMPRESSION_LEVEL = 9;
    public static final byte PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE = 1;
    public static final byte OPEN_FILE_REQUEST_CODE = 2;
    public static final byte EDIT_INPUT_CONTROLS_REQUEST_CODE = 3;
    public static final byte OPEN_DIRECTORY_REQUEST_CODE = 4;
    public final PreloaderDialog preloaderDialog = new PreloaderDialog(this);
    private boolean editInputControls = false;
    private int selectedProfileId;
    private Callback<Uri> openFileCallback;
    private SharedPreferences preferences;
    private Fragment currentFragment;
    private WallpaperView wallpaperView;
    private static final String DESKTOP = "desktop";
    private static final String PAGE = "workspace:";
    private static final String DETAIL = "detail:";
    private static final int[] ROUTES = {R.id.menu_item_containers, R.id.menu_item_shortcuts,
            R.id.menu_item_input_controls, R.id.menu_item_settings, R.id.menu_item_diagnostics, R.id.menu_item_about};
    private static final int[] DESKTOP_ACTIONS = {R.id.DesktopContainers, R.id.DesktopShortcuts, R.id.DesktopInput, R.id.DesktopSettings};
    private static final int[] DESKTOP_ICONS = {R.drawable.ic_workspace_containers, R.drawable.ic_workspace_shortcuts,
            R.drawable.ic_workspace_inputs, R.drawable.ic_workspace_settings};
    private static final int[] ROWS = {R.id.RailContainers, R.id.RailShortcuts, R.id.RailInputControls,
            R.id.RailSettings, R.id.RailDiagnostics, R.id.RailAbout};
    private static final int[] TITLES = {R.string.containers, R.string.shortcuts, R.string.input_controls,
            R.string.settings, R.string.diagnostics, R.string.about_product_title};
    private int highlightedRoute;
    private boolean sidebarShown;
    private final SharedPreferences.OnSharedPreferenceChangeListener wallpaperChanges = (prefs, key) -> {
        if (wallpaperView != null && (HomeWallpaperStore.KEY_URI.equals(key) ||
                HomeWallpaperStore.KEY_TYPE.equals(key) || HomeWallpaperStore.KEY_DIM.equals(key) ||
                HomeWallpaperStore.KEY_BLUR.equals(key))) wallpaperView.refreshFromPrefs();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppUtils.setActivityTheme(this);
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 31 && WorkspaceMotion.enabled(this)) {
            getSplashScreen().setOnExitAnimationListener(splash ->
                    splash.animate().alpha(0f).setDuration(WorkspaceMotion.duration(this, 140)).withEndAction(splash::remove).start());
        }
        setContentView(R.layout.main_activity);

        wallpaperView = findViewById(R.id.WallpaperView);
        wallpaperView.setHostActive(false);
        AppUtils.padForDisplayCutout(findViewById(R.id.LauncherChrome));
        applyImmersiveMode();
        setSupportActionBar(findViewById(R.id.Toolbar));
        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        wallpaperView.refreshFromPrefs();
        FragmentManager fragments = getSupportFragmentManager();
        fragments.addOnBackStackChangedListener(this::syncChrome);

        Intent intent = getIntent();
        editInputControls = intent.getBooleanExtra("edit_input_controls", false);
        selectedProfileId = intent.getIntExtra("selected_profile_id", 0);
        bindSidebar();
        for (int i = 0; i < DESKTOP_ACTIONS.length; i++) {
            int target = ROUTES[i];
            View action = findViewById(DESKTOP_ACTIONS[i]);
            action.setOnClickListener(v -> selectDestination(target));
            WorkspaceMotion.press(action);
        }
        View overview = findViewById(R.id.DesktopOverview);
        overview.setSelected(true);
        overview.setFocusable(false);
        if (fragments.findFragmentById(R.id.FLFragmentContainer) != null) syncChrome();
        else if (editInputControls) replaceInitial(new InputControlsFragment(selectedProfileId), "guest-editor");
        else {
            // A normal launch always opens the desktop. Only deliberate in-app intents
            // can select a section; FragmentManager restores an existing task separately.
            int requested = intent.getIntExtra("selected_menu_item_id", 0);
            Fragment initial = !Intent.ACTION_MAIN.equals(intent.getAction()) ? createPage(requested) : null;
            if (initial == null || requested == R.id.menu_item_containers) replaceInitial(new ContainersFragment(), DESKTOP);
            else replaceInitial(initial, PAGE + requested);
            int containerId = intent.getIntExtra("container_id", 0);
            String startPath = intent.getStringExtra("start_path");
            if (containerId > 0 && startPath != null) showFragment(new ContainerFileManagerFragment(containerId, startPath));
        }
        if (!editInputControls && !requestAppPermissions()) RootFSInstaller.installIfNeeded(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        preferences.registerOnSharedPreferenceChangeListener(wallpaperChanges);
        wallpaperView.refreshFromPrefs();
        wallpaperView.setHostActive(true);
    }

    @Override
    protected void onStop() {
        wallpaperView.setHostActive(false);
        preferences.unregisterOnSharedPreferenceChangeListener(wallpaperChanges);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        preloaderDialog.close();
        openFileCallback = null;
        super.onDestroy();
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.setSystemLocale(newBase));
    }

    /**
     * Sticky immersive full screen: system bars and the gesture indicator are
     * hidden while the launcher is active and reappear only as transient
     * overlays on swipe (standard Android behaviour, no unsafe workarounds).
     * Reapplied on every window-focus regain so dialogs, popup menus, the
     * nav rail or returning from XServer can never leave the bars
     * permanently restored.
     */
    private void applyImmersiveMode() {
        AppUtils.hideSystemUI(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) applyImmersiveMode();
    }

    /**
     * The action-bar indicator PNGs are white; tint them with the chrome
     * colour so navigation stays legible in the light theme too.
     */
    private void setHomeAsUpIndicatorTinted(int drawableRes, int color) {
        ActionBar actionBar = getSupportActionBar();
        if (actionBar == null) return;
        Drawable drawable = ContextCompat.getDrawable(this, drawableRes);
        if (drawable == null) return;
        Drawable wrapped = DrawableCompat.wrap(drawable.mutate());
        DrawableCompat.setTint(wrapped, color);
        actionBar.setHomeAsUpIndicator(wrapped);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                RootFSInstaller.installIfNeeded(this);
            }
            else finish();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.OPEN_FILE_REQUEST_CODE) {
            Callback<Uri> callback = openFileCallback;
            openFileCallback = null;
            if (callback != null && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) callback.call(data.getData());
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        sizeSidebar();
        syncChrome();
        if ((newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) && currentFragment instanceof BaseFileManagerFragment) {
            ((BaseFileManagerFragment)currentFragment).onOrientationChanged();
        }
    }

    @Override
    public void onBackPressed() {
        FragmentManager fragments = getSupportFragmentManager();
        if (fragments.isStateSaved() || isFinishing()) return;
        if (currentFragment instanceof BaseFileManagerFragment && ((BaseFileManagerFragment<?>) currentFragment).onBackPressed()) return;
        if (currentFragment instanceof ContainersFragment && ((ContainersFragment) currentFragment).dismissPicker()) return;
        if (fragments.popBackStackImmediate()) return;
        if (editInputControls) {
            setResult(RESULT_OK);
            finish();
        } else if (sidebarShown) goHome();
        else super.onBackPressed();
    }

    public void setOpenFileCallback(Callback<Uri> openFileCallback) {
        this.openFileCallback = openFileCallback;
    }

    private boolean requestAppPermissions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return false;

        String[] permissions = new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE};
        ActivityCompat.requestPermissions(this, permissions, PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE);
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (!editInputControls) {
            menu.add(Menu.NONE, R.id.LauncherSettings, 100, R.string.launcher_navigation_title)
                    .setIcon(R.drawable.ic_workspace_settings).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.LauncherSettings) {
            selectDestination(R.id.menu_item_settings);
            return true;
        }
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        onBackPressed();
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem navigation = menu.findItem(R.id.LauncherSettings);
        if (navigation != null) navigation.setVisible(!sidebarShown);
        int tint = resolveChromeText();
        for (int i = 0; i < menu.size(); i++) {
            Drawable icon = menu.getItem(i).getIcon();
            if (icon != null) DrawableCompat.setTint(icon.mutate(), tint);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    private int resolveChromeText() {
        android.util.TypedValue value = new android.util.TypedValue();
        getTheme().resolveAttribute(R.attr.colorPrimaryText, value, true);
        return value.data;
    }

    private void bindSidebar() {
        findViewById(R.id.WorkspaceBack).setOnClickListener(v -> onBackPressed());
        findViewById(R.id.WorkspaceHome).setOnClickListener(v -> goHome());
        for (int i = 0; i < ROWS.length; i++) {
            final int route = ROUTES[i];
            View row = findViewById(ROWS[i]);
            row.setOnClickListener(v -> selectDestination(route));
            WorkspaceMotion.press(row);
        }
        WorkspaceMotion.press(findViewById(R.id.WorkspaceBack));
        WorkspaceMotion.press(findViewById(R.id.WorkspaceHome));
        sizeSidebar();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int wideRailWidth(int viewportDp) {
        return dp(Math.max(160, Math.min(206, viewportDp * .19f)));
    }

    private void sizeSidebar() {
        View sidebar = findViewById(R.id.WorkspaceSidebar);
        if (sidebar == null) return;
        int width = getResources().getConfiguration().screenWidthDp;
        boolean compact = width < 475;
        android.view.ViewGroup.LayoutParams lp = sidebar.getLayoutParams();
        lp.width = compact ? dp(58) : wideRailWidth(width);
        sidebar.setLayoutParams(lp);
        findViewById(R.id.SidebarBrandWordmark).setVisibility(compact ? View.GONE : View.VISIBLE);
        android.widget.LinearLayout actions = findViewById(R.id.WorkspaceRailActions);
        actions.setOrientation(compact ? android.widget.LinearLayout.VERTICAL : android.widget.LinearLayout.HORIZONTAL);
        actions.getLayoutParams().height = dp(compact ? 96 : 48);
        for (int action : new int[]{R.id.WorkspaceBack, R.id.WorkspaceHome}) {
            findViewById(action).setLayoutParams(new android.widget.LinearLayout.LayoutParams(compact ? -1 : 0, compact ? dp(48) : -1, compact ? 0 : 1));
        }
        for (int i = 0; i < ROWS.length; i++) {
            androidx.appcompat.widget.AppCompatButton button = findViewById(ROWS[i]);
            button.setText(compact ? null : getText(TITLES[i]));
            button.setContentDescription(getText(TITLES[i]));
            button.setTooltipText(getText(TITLES[i]));
            button.setGravity(compact ? android.view.Gravity.CENTER : android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            button.setPaddingRelative(compact ? dp(15) : dp(8), 0, dp(4), 0);
        }
    }

    private Fragment createPage(int route) {
        if (route == R.id.menu_item_containers) return new ContainersFragment().libraryPage();
        if (route == R.id.menu_item_shortcuts) return new ShortcutsFragment();
        if (route == R.id.menu_item_input_controls) return new InputControlsFragment(selectedProfileId);
        if (route == R.id.menu_item_settings) return new SettingsFragment();
        if (route == R.id.menu_item_diagnostics) return new WorkspaceInfoFragment().withPage(WorkspaceInfoFragment.DIAGNOSTICS);
        if (route == R.id.menu_item_about) return new WorkspaceInfoFragment().withPage(WorkspaceInfoFragment.ABOUT);
        return null;
    }

    public void selectDestination(int route) {
        FragmentManager manager = getSupportFragmentManager();
        if (manager.isStateSaved() || isFinishing() || editInputControls) return;
        if (currentFragment != null && (PAGE + route).equals(currentFragment.getTag())) return;
        Fragment page = createPage(route);
        if (page == null) return;
        if (currentFragment instanceof ContainersFragment) ((ContainersFragment) currentFragment).dismissPicker();
        push(page, PAGE + route);
    }

    public void goHome() {
        FragmentManager manager = getSupportFragmentManager();
        if (manager.isStateSaved() || isFinishing() || editInputControls) return;
        if (manager.getBackStackEntryCount() > 0) manager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        if (currentFragment == null || !DESKTOP.equals(currentFragment.getTag())) replaceInitial(new ContainersFragment(), DESKTOP);
    }

    private void replaceInitial(Fragment fragment, String tag) {
        getSupportFragmentManager().beginTransaction().setReorderingAllowed(true)
                .replace(R.id.FLFragmentContainer, fragment, tag).commitNow();
        syncChrome();
    }

    public void showFragment(Fragment fragment) {
        if (getSupportFragmentManager().isStateSaved() || isFinishing()) return;
        push(fragment, DETAIL + activeRoute());
    }

    private void push(Fragment fragment, String tag) {
        FragmentManager manager = getSupportFragmentManager();
        androidx.fragment.app.FragmentTransaction transaction = manager.beginTransaction().setReorderingAllowed(true);
        if (WorkspaceMotion.enabled(this)) {
            if (WorkspaceMotion.intensity(this) == 1) transaction.setCustomAnimations(R.anim.workspace_gentle_enter, 0, R.anim.workspace_gentle_enter, 0);
            else transaction.setCustomAnimations(R.anim.workspace_enter, 0, R.anim.workspace_back, 0);
        }
        transaction.replace(R.id.FLFragmentContainer, fragment, tag).addToBackStack(tag).commit();
        manager.executePendingTransactions();
    }

    private int activeRoute() {
        String tag = currentFragment == null ? null : currentFragment.getTag();
        if (tag == null) return 0;
        if (tag.startsWith(PAGE)) return Integer.parseInt(tag.substring(PAGE.length()));
        if (tag.startsWith(DETAIL)) return Integer.parseInt(tag.substring(DETAIL.length()));
        return 0;
    }

    private void placeDesktopNavigation(boolean desktop) {
        android.widget.FrameLayout rail = findViewById(R.id.DesktopRailHost);
        android.widget.FrameLayout tabs = findViewById(R.id.DesktopTabsHost);
        android.widget.LinearLayout nav = findViewById(R.id.PremiumTaskbar);
        Configuration config = getResources().getConfiguration();
        boolean wide = config.screenWidthDp >= 620 && config.screenHeightDp >= 295;
        boolean changed = (nav.getOrientation() == android.widget.LinearLayout.VERTICAL) != wide;
        android.widget.FrameLayout target = wide ? rail : tabs;
        if (nav.getParent() != target) {
            ((android.view.ViewGroup)nav.getParent()).removeView(nav);
            target.addView(nav, new android.widget.FrameLayout.LayoutParams(-1, wide ? -1 : -2));
            changed = true;
        }
        rail.getLayoutParams().width = wideRailWidth(config.screenWidthDp);
        rail.setVisibility(desktop && wide ? View.VISIBLE : View.GONE);
        tabs.setVisibility(desktop && !wide ? View.VISIBLE : View.GONE);
        if (!changed && nav.getTag() != null) return;
        nav.setTag(Boolean.TRUE);
        nav.setOrientation(wide ? android.widget.LinearLayout.VERTICAL : android.widget.LinearLayout.HORIZONTAL);
        int densityPadding = Math.round((wide ? 8 : 3) * getResources().getDisplayMetrics().density);
        nav.setPaddingRelative(densityPadding, densityPadding, densityPadding, densityPadding);
        findViewById(R.id.DesktopRailHeader).setVisibility(wide ? View.VISIBLE : View.GONE);
        findViewById(R.id.DesktopRailClock).setVisibility(wide ? View.VISIBLE : View.GONE);
        for (int i = 0; i < DESKTOP_ACTIONS.length; i++) {
            androidx.appcompat.widget.AppCompatButton item = findViewById(DESKTOP_ACTIONS[i]);
            int icon = DESKTOP_ICONS[i];
            item.setText(!wide && i == 2 ? R.string.station_compact_controls : TITLES[i]);
            item.setContentDescription(getText(TITLES[i]));
            item.setTextSize(wide ? 13 : 11);
            item.setGravity(wide ? android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL : android.view.Gravity.CENTER);
            item.setPaddingRelative(wide ? densityPadding : 0, 0, wide ? densityPadding : 0, 0);
            item.setCompoundDrawablesRelativeWithIntrinsicBounds(wide ? icon : 0, wide ? 0 : icon, 0, 0);
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(item, ContextCompat.getColorStateList(this, R.color.workspace_nav_text));
            item.setLayoutParams(new android.widget.LinearLayout.LayoutParams(wide ? -1 : 0, -2, wide ? 0 : 1));
        }
    }

    private void placeWallpaper(boolean desktop) {
        android.widget.FrameLayout host = desktop ? currentFragment.requireView().findViewById(R.id.StationWallpaperStage) : findViewById(R.id.WallpaperHost);
        if (host == null || wallpaperView.getParent() == host) return;
        if (wallpaperView.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup)wallpaperView.getParent()).removeView(wallpaperView);
        }
        host.addView(wallpaperView, 0, new android.widget.FrameLayout.LayoutParams(-1, -1));
    }

    private void syncChrome() {
        currentFragment = getSupportFragmentManager().findFragmentById(R.id.FLFragmentContainer);
        if (currentFragment == null) return;
        int route = activeRoute();
        sidebarShown = route != 0 && !editInputControls;
        findViewById(R.id.WorkspaceSidebar).setVisibility(sidebarShown ? View.VISIBLE : View.GONE);
        boolean desktop = DESKTOP.equals(currentFragment.getTag());
        placeDesktopNavigation(desktop);
        findViewById(R.id.WorkspaceDivider).setVisibility(sidebarShown ? View.VISIBLE : View.GONE);
        placeWallpaper(desktop && currentFragment.getView() != null);
        boolean showWallpaper = desktop
                || currentFragment instanceof ShortcutsFragment;
        findViewById(R.id.WorkspaceContent).setBackgroundColor(!showWallpaper
                ? resolveSurface() : android.graphics.Color.TRANSPARENT);
        wallpaperView.setPlaybackAllowed(showWallpaper);
        for (int i = 0; i < ROWS.length; i++) {
            View row = findViewById(ROWS[i]);
            boolean selected = ROUTES[i] == route;
            row.setSelected(selected);
            if (selected && highlightedRoute != 0 && highlightedRoute != route) WorkspaceMotion.reveal(row);
        }
        highlightedRoute = route;
        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.Toolbar);
        int chromeColor = resolveChromeText();
        toolbar.setTitleTextColor(chromeColor);
        ActionBar bar = getSupportActionBar();
        if (bar == null) return;
        boolean back = !sidebarShown && (editInputControls || !DESKTOP.equals(currentFragment.getTag()));
        bar.setDisplayHomeAsUpEnabled(back);
        if (back) {
            bar.setHomeActionContentDescription(R.string.go_back);
            setHomeAsUpIndicatorTinted(R.drawable.ic_workspace_back, chromeColor);
        }
        Drawable logo = null;
        if (!sidebarShown && !back) {
            int mark = PremiumAppearance.selection(this, PremiumAppearance.MARK, R.array.premium_mark_names);
            int icon = mark == 0 ? R.drawable.ic_oblivion_toolbar
                    : PremiumAppearance.resource(this, R.array.premium_marks, mark);
            logo = androidx.appcompat.content.res.AppCompatResources.getDrawable(this, icon);
            if (logo != null) {
                logo = DrawableCompat.wrap(logo.mutate());
                DrawableCompat.setTint(logo, AppUtils.getThemeColor(this, R.attr.colorSecondaryAccent));
            }
        }
        toolbar.setLogo(logo);
        if (DESKTOP.equals(currentFragment.getTag())) bar.setTitle(R.string.app_name);
        else if ((PAGE + route).equals(currentFragment.getTag())) {
            for (int i = 0; i < ROUTES.length; i++) if (ROUTES[i] == route) bar.setTitle(TITLES[i]);
        } else if (currentFragment instanceof WorkspaceInfoFragment) bar.setTitle(R.string.legal_notices);
        invalidateOptionsMenu();
    }

    private int resolveSurface() {
        android.util.TypedValue value = new android.util.TypedValue();
        getTheme().resolveAttribute(R.attr.colorPrimarySurface, value, true);
        return value.data;
    }
}
