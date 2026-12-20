package com.oblivion.os;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.Menu;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.IntRange;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.oblivion.os.contentdialog.AboutDialog;
import com.oblivion.os.contentdialog.DiagnosticsDialog;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.core.HomeWallpaperStore;
import com.oblivion.os.widget.WallpaperView;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.LocaleHelper;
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
    private int rootDestination = R.id.menu_item_containers;
    private int previousDestination = R.id.menu_item_containers;
    private ContentDialog destinationDialog;
    private final SharedPreferences.OnSharedPreferenceChangeListener wallpaperChanges = (prefs, key) -> {
        if (wallpaperView != null && (HomeWallpaperStore.KEY_URI.equals(key) ||
                HomeWallpaperStore.KEY_TYPE.equals(key) || HomeWallpaperStore.KEY_DIM.equals(key) ||
                HomeWallpaperStore.KEY_BLUR.equals(key))) wallpaperView.refreshFromPrefs();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppUtils.setActivityTheme(this);
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            getSplashScreen().setOnExitAnimationListener(splash ->
                    splash.animate().alpha(0f).setDuration(140).withEndAction(splash::remove).start());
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
        if (savedInstanceState != null) {
            rootDestination = savedInstanceState.getInt("root_destination", R.id.menu_item_containers);
            previousDestination = savedInstanceState.getInt("previous_destination", R.id.menu_item_containers);
        }
        if (fragments.findFragmentById(R.id.FLFragmentContainer) != null) syncChrome();
        else if (editInputControls) selectDestination(R.id.menu_item_input_controls);
        else {
            int fallback = preferences.getBoolean("show_shortcuts_first", false) ? R.id.menu_item_shortcuts : R.id.menu_item_containers;
            selectDestination(intent.getIntExtra("selected_menu_item_id", fallback));
            if (currentFragment == null) selectDestination(fallback);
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
        if (destinationDialog != null) destinationDialog.dismiss();
        preloaderDialog.close();
        openFileCallback = null;
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt("root_destination", rootDestination);
        state.putInt("previous_destination", previousDestination);
        super.onSaveInstanceState(state);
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
        if ((newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) && currentFragment instanceof BaseFileManagerFragment) {
            ((BaseFileManagerFragment)currentFragment).onOrientationChanged();
        }
    }

    @Override
    public void onBackPressed() {
        FragmentManager fragments = getSupportFragmentManager();
        if (fragments.isStateSaved() || isFinishing()) return;
        if (destinationDialog != null) { destinationDialog.dismiss(); return; }
        if (currentFragment instanceof BaseFileManagerFragment && ((BaseFileManagerFragment<?>) currentFragment).onBackPressed()) return;
        if (currentFragment instanceof ContainersFragment && ((ContainersFragment) currentFragment).dismissPicker()) return;
        if (fragments.popBackStackImmediate()) return;
        if (editInputControls) {
            setResult(RESULT_OK);
            finish();
        }
        else if (rootDestination == R.id.menu_item_containers) finish();
        else {
            int destination = previousDestination != rootDestination ? previousDestination : R.id.menu_item_containers;
            previousDestination = R.id.menu_item_containers;
            selectRoot(destination);
        }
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
                    .setIcon(R.drawable.icon_settings).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.LauncherSettings) {
            showLauncherNavigation();
            return true;
        }
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        onBackPressed();
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        for (int i = 0; i < menu.size(); i++) {
            Drawable icon = menu.getItem(i).getIcon();
            if (icon != null) DrawableCompat.setTint(icon.mutate(), ContextCompat.getColor(this, R.color.oblivion_moon));
        }
        return super.onPrepareOptionsMenu(menu);
    }

    public void selectDestination(int itemId) {
        FragmentManager fragments = getSupportFragmentManager();
        if (fragments.isStateSaved() || isFinishing() || destinationDialog != null) return;
        if (itemId == R.id.menu_item_about || itemId == R.id.menu_item_diagnostics) {
            destinationDialog = itemId == R.id.menu_item_about ? new AboutDialog(this) : new DiagnosticsDialog(this);
            destinationDialog.setOnDismissListener(dialog -> {
                destinationDialog = null;
                if (!isFinishing() && !isDestroyed()) {
                    applyImmersiveMode();
                }
            });
            destinationDialog.show();
            return;
        }
        if (itemId != rootDestination && currentFragment != null) previousDestination = rootDestination;
        selectRoot(itemId);
    }

    private void selectRoot(int itemId) {
        FragmentManager fragments = getSupportFragmentManager();
        if (fragments.getBackStackEntryCount() > 0) fragments.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        if (rootDestination == itemId && currentFragment != null) return;
        final Fragment fragment;
        switch (itemId) {
            case R.id.menu_item_shortcuts:
                preferences.edit().putBoolean("show_shortcuts_first", true).apply();
                fragment = new ShortcutsFragment();
                break;
            case R.id.menu_item_containers:
                preferences.edit().putBoolean("show_shortcuts_first", false).apply();
                fragment = new ContainersFragment();
                break;
            case R.id.menu_item_input_controls:
                fragment = new InputControlsFragment(selectedProfileId);
                break;
            case R.id.menu_item_settings:
                fragment = new SettingsFragment();
                break;
            default: return;
        }
        rootDestination = itemId;
        fragments.beginTransaction().setReorderingAllowed(true).setCustomAnimations(R.anim.glass_enter, 0)
                .replace(R.id.FLFragmentContainer, fragment).commitNow();
        syncChrome();
    }

    private void showLauncherNavigation() {
        if (getSupportFragmentManager().isStateSaved() || isFinishing() || destinationDialog != null) return;
        if (currentFragment instanceof ContainersFragment) ((ContainersFragment)currentFragment).dismissPicker();
        View navigation = getLayoutInflater().inflate(R.layout.launcher_navigation, null);
        if (getResources().getConfiguration().screenWidthDp < 480) {
            LinearLayout rows = navigation.findViewById(R.id.LauncherDestinationRows);
            for (int i = 0; i < rows.getChildCount(); i++) {
                LinearLayout pair = (LinearLayout)rows.getChildAt(i);
                pair.setOrientation(LinearLayout.VERTICAL);
                for (int j = 0; j < pair.getChildCount(); j++) {
                    pair.getChildAt(j).setLayoutParams(new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                }
            }
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.launcher_navigation_title)
                .setView(navigation)
                .setNegativeButton(R.string.go_back, null)
                .create();
        wireNavigation(navigation, dialog, R.id.RailContainers, R.id.menu_item_containers);
        wireNavigation(navigation, dialog, R.id.RailShortcuts, R.id.menu_item_shortcuts);
        wireNavigation(navigation, dialog, R.id.RailInputControls, R.id.menu_item_input_controls);
        wireNavigation(navigation, dialog, R.id.RailSettings, R.id.menu_item_settings);
        wireNavigation(navigation, dialog, R.id.RailDiagnostics, R.id.menu_item_diagnostics);
        wireNavigation(navigation, dialog, R.id.RailAbout, R.id.menu_item_about);
        dialog.setOnDismissListener(ignored -> {
            if (!isFinishing() && !isDestroyed()) applyImmersiveMode();
        });
        dialog.show();
        // The app accent is a fill color, not readable text on the alert surface.
        // Resolve text color from the dialog theme, which owns that surface.
        TypedArray colors = dialog.getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
        ColorStateList textColor = colors.getColorStateList(0);
        colors.recycle();
        if (textColor != null) dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(textColor);
    }

    private void wireNavigation(View navigation, AlertDialog dialog, int row, int destination) {
        navigation.findViewById(row).setOnClickListener(ignored -> {
            dialog.dismiss();
            selectDestination(destination);
        });
    }

    public void showFragment(Fragment fragment) {
        FragmentManager fragments = getSupportFragmentManager();
        if (fragments.isStateSaved() || isFinishing() || destinationDialog != null) return;
        fragments.beginTransaction().setReorderingAllowed(true)
                .setCustomAnimations(R.anim.glass_enter, 0, R.anim.glass_enter, 0)
                .replace(R.id.FLFragmentContainer, fragment)
                .addToBackStack("launcher-detail").commit();
        fragments.executePendingTransactions();
    }

    private void syncChrome() {
        currentFragment = getSupportFragmentManager().findFragmentById(R.id.FLFragmentContainer);
        if (currentFragment == null) return;
        wallpaperView.setPlaybackAllowed(currentFragment instanceof ContainersFragment || currentFragment instanceof ShortcutsFragment);
        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.Toolbar);
        int chromeColor = ContextCompat.getColor(this, R.color.oblivion_moon);
        toolbar.setTitleTextColor(chromeColor);
        ActionBar bar = getSupportActionBar();
        if (bar == null) return;
        boolean back = editInputControls || !(currentFragment instanceof ContainersFragment);
        bar.setDisplayHomeAsUpEnabled(back);
        if (back) {
            bar.setHomeActionContentDescription(R.string.go_back);
            setHomeAsUpIndicatorTinted(R.drawable.icon_action_bar_back, chromeColor);
        }
        toolbar.setLogo(back ? null : ContextCompat.getDrawable(this, R.drawable.ic_oblivion_toolbar));
    }
}
