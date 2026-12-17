package com.oblivion.os;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.IntRange;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.google.android.material.navigation.NavigationView;
import com.oblivion.os.contentdialog.AboutDialog;
import com.oblivion.os.contentdialog.DiagnosticsDialog;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.LocaleHelper;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.xenvironment.RootFSInstaller;

public class MainActivity extends AppCompatActivity implements NavigationView.OnNavigationItemSelectedListener {
    public static final boolean DEBUG_MODE = false; // FIXME change to false
    public static final @IntRange(from = 1, to = 19) byte CONTAINER_PATTERN_COMPRESSION_LEVEL = 9;
    public static final byte PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE = 1;
    public static final byte OPEN_FILE_REQUEST_CODE = 2;
    public static final byte EDIT_INPUT_CONTROLS_REQUEST_CODE = 3;
    public static final byte OPEN_DIRECTORY_REQUEST_CODE = 4;
    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    public final PreloaderDialog preloaderDialog = new PreloaderDialog(this);
    private boolean editInputControls = false;
    private int selectedProfileId;
    private Callback<Uri> openFileCallback;
    private SharedPreferences preferences;
    private Fragment currentFragment;
    private View wallpaperView;
    private View toolbarView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppUtils.setActivityTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.main_activity);

        drawerLayout = findViewById(R.id.DrawerLayout);
        navigationView = findViewById(R.id.NavigationView);
        navigationView.setNavigationItemSelectedListener(this);
        wallpaperView = findViewById(R.id.WallpaperView);
        toolbarView = findViewById(R.id.Toolbar);
        applyImmersiveMode();

        setSupportActionBar(findViewById(R.id.Toolbar));
        ActionBar actionBar = getSupportActionBar();
        actionBar.setDisplayHomeAsUpEnabled(true);

        preferences = PreferenceManager.getDefaultSharedPreferences(this);

        Intent intent = getIntent();
        editInputControls = intent.getBooleanExtra("edit_input_controls", false);
        if (editInputControls) {
            selectedProfileId = intent.getIntExtra("selected_profile_id", 0);
            actionBar.setHomeAsUpIndicator(R.drawable.icon_action_bar_back);
            MenuItem inputControlsItem = navigationView.getMenu().findItem(R.id.menu_item_input_controls);
            if (inputControlsItem != null) onNavigationItemSelected(inputControlsItem);
            navigationView.setCheckedItem(R.id.menu_item_input_controls);
        }
        else {
            boolean showShortcutsFirst = preferences.getBoolean("show_shortcuts_first", false);
            int selectedMenuItemId = intent.getIntExtra("selected_menu_item_id", 0);
            int menuItemId = selectedMenuItemId > 0 ? selectedMenuItemId : (showShortcutsFirst ? R.id.menu_item_shortcuts : R.id.menu_item_containers);

            actionBar.setHomeAsUpIndicator(R.drawable.icon_action_bar_menu);
            // Guard findItem(): an unknown id from the intent would otherwise NPE.
            MenuItem initialItem = navigationView.getMenu().findItem(menuItemId);
            if (initialItem != null) onNavigationItemSelected(initialItem);
            navigationView.setCheckedItem(menuItemId);
            if (!requestAppPermissions()) RootFSInstaller.installIfNeeded(this);

            int containerId = intent.getIntExtra("container_id", 0);
            String startPath = intent.getStringExtra("start_path");
            if (containerId > 0 && startPath != null) {
                showFragment(new ContainerFileManagerFragment(containerId, startPath));
            }
        }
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
     * navigation drawer or returning from XServer can never leave the bars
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
     * White chrome while the toolbar floats over the wallpaper (home);
     * theme text colour everywhere else. The action-bar indicator PNGs are
     * white, so they are tinted here to stay legible in the light theme.
     */
    private void applyToolbarChrome(boolean overWallpaper) {
        ActionBar actionBar = getSupportActionBar();
        if (actionBar == null) return;
        int titleColor = overWallpaper
            ? ContextCompat.getColor(this, R.color.oblivion_moon)
            : AppUtils.getThemeColor(this, R.attr.colorPrimaryText);
        actionBar.setTitleTextColor(titleColor);
        android.graphics.drawable.Drawable indicator = actionBar.getHomeAsUpIndicator();
        if (indicator != null) {
            androidx.core.graphics.drawable.DrawableCompat.wrap(indicator.mutate())
                .setTint(titleColor);
        }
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
        if (requestCode == MainActivity.OPEN_FILE_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (openFileCallback != null) {
                openFileCallback.call(data.getData());
                openFileCallback = null;
            }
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
        // Back with the navigation drawer open closes the drawer first instead
        // of navigating or finishing underneath it.
        if (drawerLayout != null && drawerLayout.isDrawerOpen(GravityCompat.START)) {
            drawerLayout.closeDrawers();
            return;
        }

        if (currentFragment != null && currentFragment.isVisible()) {
            if (currentFragment instanceof BaseFileManagerFragment) {
                BaseFileManagerFragment fileManagerFragment = (BaseFileManagerFragment)currentFragment;
                if (fileManagerFragment.onBackPressed()) return;
            }
            else if (currentFragment instanceof ContainersFragment) {
                // Home screen: exit. Do not fall through to showFragment() —
                // committing a transaction while finishing can throw
                // IllegalStateException after onSaveInstanceState.
                finish();
                return;
            }
        }

        showFragment(new ContainersFragment());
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
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        int itemId = menuItem.getItemId();
        if (itemId == R.id.menu_item_add ||
            itemId == R.id.menu_item_home ||
            itemId == R.id.menu_item_view_style ||
            itemId == R.id.menu_item_new_folder) {
            return super.onOptionsItemSelected(menuItem);
        }
        else {
            if (editInputControls) {
                setResult(RESULT_OK);
                finish();
            }
            else {
                if (currentFragment instanceof ContainerDetailFragment) {
                    onBackPressed();
                    return true;
                }
                if (currentFragment instanceof BaseFileManagerFragment) {
                    BaseFileManagerFragment fileManagerFragment = (BaseFileManagerFragment)currentFragment;
                    if (fileManagerFragment.onOptionsMenuClicked()) return true;
                }
                drawerLayout.openDrawer(GravityCompat.START);
            }
            return true;
        }
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        FragmentManager fragmentManager = getSupportFragmentManager();
        if (fragmentManager.getBackStackEntryCount() > 0 && !fragmentManager.isStateSaved()) {
            fragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        }

        int itemId = item.getItemId();
        if (itemId == R.id.menu_item_shortcuts || itemId == R.id.menu_item_containers ||
            itemId == R.id.menu_item_input_controls || itemId == R.id.menu_item_settings) {
            clearCheckedItems(navigationView.getMenu());
            item.setChecked(true);
        }

        switch (itemId) {
            case R.id.menu_item_shortcuts:
                preferences.edit().putBoolean("show_shortcuts_first", true).apply();
                showFragment(new ShortcutsFragment());
                break;
            case R.id.menu_item_containers:
                preferences.edit().putBoolean("show_shortcuts_first", false).apply();
                showFragment(new ContainersFragment());
                break;
            case R.id.menu_item_input_controls:
                showFragment(new InputControlsFragment(selectedProfileId));
                break;
            case R.id.menu_item_settings:
                showFragment(new SettingsFragment());
                break;
            case R.id.menu_item_diagnostics:
                (new DiagnosticsDialog(this)).show();
                drawerLayout.closeDrawers();
                break;
            case R.id.menu_item_about:
                (new AboutDialog(this)).show();
                drawerLayout.closeDrawers();
                break;
        }
        return true;
    }

    private void clearCheckedItems(Menu menu) {
        for (int i = 0; i < menu.size(); i++) {
            MenuItem menuItem = menu.getItem(i);
            menuItem.setChecked(false);
            if (menuItem.hasSubMenu()) clearCheckedItems(menuItem.getSubMenu());
        }
    }

    public void showFragment(Fragment fragment) {
        FragmentManager fragmentManager = getSupportFragmentManager();
        if (!fragmentManager.isStateSaved()) {
            fragmentManager.beginTransaction()
                .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
                .replace(R.id.FLFragmentContainer, fragment)
                .commitAllowingStateLoss();
        }

        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(fragment instanceof ContainerDetailFragment
                ? R.drawable.icon_action_bar_back : R.drawable.icon_action_bar_menu);
        }
        boolean overWallpaper = fragment instanceof ContainersFragment;
        if (wallpaperView != null) {
            wallpaperView.setVisibility(overWallpaper ? View.VISIBLE : View.GONE);
        }
        applyToolbarChrome(overWallpaper);
        // Fragments set their own action-bar indicator while their view is
        // created (after this commit executes); re-apply the tint once that
        // has happened so every screen keeps legible chrome.
        if (toolbarView != null) {
            final boolean chrome = overWallpaper;
            toolbarView.post(() -> applyToolbarChrome(chrome));
        }
        drawerLayout.closeDrawer(GravityCompat.START);
        currentFragment = fragment;
    }
}