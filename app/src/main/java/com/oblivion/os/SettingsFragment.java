package com.oblivion.os;

import android.app.Activity;
import android.content.Context;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiManager;
import android.net.Uri;
import android.widget.ScrollView;
import android.widget.Toast;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.content.ContextCompat;
import android.app.NotificationManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.PreferenceManager;

import com.oblivion.os.box64.Box64EditPresetDialog;
import com.oblivion.os.box64.Box64Preset;
import com.oblivion.os.box64.Box64PresetManager;
import com.oblivion.os.container.Container;
import com.oblivion.os.container.ContainerManager;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.contentdialog.GamepadPlayerConfigDialog;
import com.oblivion.os.contentdialog.SoundFontTestDialog;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.WorkspaceMotion;
import com.oblivion.os.core.PremiumAppearance;
import com.oblivion.os.contentdialog.AppearanceGallery;
import com.oblivion.os.core.HomeWallpaperStore;
import com.oblivion.os.core.WallpaperMedia;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.core.ArrayUtils;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.DefaultVersion;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.GeneralComponents;
import com.oblivion.os.core.LocaleHelper;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.core.StringUtils;
import com.oblivion.os.core.WineInfo;
import com.oblivion.os.core.WineInstaller;
import com.oblivion.os.services.NotificationUtils;
import com.oblivion.os.widget.ColorPickerView;
import com.oblivion.os.widget.LogView;
import com.oblivion.os.widget.SeekBar;
import com.oblivion.os.widget.WallpaperView;
import com.oblivion.os.winhandler.GamepadHandler;
import com.oblivion.os.xenvironment.RootFS;
import com.oblivion.os.xenvironment.RootFSInstaller;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class SettingsFragment extends Fragment {
    public static final String DEFAULT_WINE_DEBUG_CHANNELS = "warn,err,fixme";
    public static final byte APP_THEME_LIGHT = 0;
    public static final byte APP_THEME_DARK = 1;
    public static final byte APP_THEME_DEFAULT = APP_THEME_DARK;
    private Callback<Uri> selectWineFileCallback;
    private WallpaperView wallpaperPreview;
    private java.util.concurrent.atomic.AtomicBoolean wallpaperImportCancelled;
    private int wallpaperProgress = -2;
    private ContentDialog previewDialog;
    private Uri wallpaperUri;
    private boolean videoNeedsPreview;
    private int wallpaperType;
    private int wallpaperDim;
    private int wallpaperBlur;
    private int wallpaperMessage;
    private boolean wallpaperSaving;
    private int requestedWallpaperType;
    private int selectedSection;
    private int wallpaperOperation;
    private boolean wallpaperBusy;
    private final androidx.activity.result.ActivityResultLauncher<String[]> wallpaperPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null && wallpaperPreview != null) stageWallpaper(uri, requestedWallpaperType);
            });
    private PreloaderDialog preloaderDialog;
    private SharedPreferences preferences;
    private View sidebarSaveActions;
    private MidiManager midiManager;
    private MidiManager.DeviceCallback midiDeviceCallback;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(false);
        preloaderDialog = new PreloaderDialog(getActivity());
        if (savedInstanceState != null) {
            selectedSection = savedInstanceState.getInt("settings_section");
            requestedWallpaperType = savedInstanceState.getInt("wallpaper_pick_type");
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        sidebarSaveActions = view.findViewById(R.id.SettingsActions);
        ViewGroup host = requireActivity().findViewById(R.id.SettingsSaveHost);
        ((ViewGroup)sidebarSaveActions.getParent()).removeView(sidebarSaveActions);
        host.addView(sidebarSaveActions, new android.widget.FrameLayout.LayoutParams(-1, -2));
        android.widget.Button save = sidebarSaveActions.findViewById(R.id.BTConfirm);
        save.setTextSize(getResources().getConfiguration().screenWidthDp < 475 ? 11 : 15);
        AppUtils.padForLauncherActions(sidebarSaveActions);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("settings_section", selectedSection);
        outState.putInt("wallpaper_pick_type", requestedWallpaperType);
        if (wallpaperPreview != null && hasWallpaperChanges()) {
            outState.putParcelable("wallpaper_draft_uri", wallpaperUri);
            outState.putInt("wallpaper_draft_type", wallpaperType);
            outState.putInt("wallpaper_draft_dim", wallpaperDim);
            outState.putInt("wallpaper_draft_blur", wallpaperBlur);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.OPEN_FILE_REQUEST_CODE) {
            Callback<Uri> callback = selectWineFileCallback;
            selectWineFileCallback = null;
            if (callback != null && resultCode == Activity.RESULT_OK && data != null && data.getData() != null && getView() != null) {
                callback.call(data.getData());
            }
        }
    }

    private void setPreviewHostActive(boolean active) {
        if (previewDialog != null) {
            WallpaperView view = previewDialog.findViewById(R.id.DialogWallpaperPreview);
            if (view != null) view.setHostActive(active);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        setPreviewHostActive(true);
    }

    @Override
    public void onStop() {
        setPreviewHostActive(false);
        if (wallpaperImportCancelled != null) wallpaperImportCancelled.set(true);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (sidebarSaveActions != null && sidebarSaveActions.getParent() instanceof ViewGroup) {
            ((ViewGroup)sidebarSaveActions.getParent()).removeView(sidebarSaveActions);
        }
        sidebarSaveActions = null;
        wallpaperOperation++;
        if (wallpaperImportCancelled != null) wallpaperImportCancelled.set(true);
        wallpaperBusy = false;
        wallpaperSaving = false;
        wallpaperMessage = 0;
        if (isRemoving() || (getActivity() != null && getActivity().isFinishing())) discardWallpaperDraft(wallpaperUri);
        wallpaperPreview = null;
        if (midiManager != null && midiDeviceCallback != null) midiManager.unregisterDeviceCallback(midiDeviceCallback);
        midiManager = null;
        midiDeviceCallback = null;
        selectWineFileCallback = null;
        if (previewDialog != null) previewDialog.dismiss();
        if (preloaderDialog != null) preloaderDialog.close();
        super.onDestroyView();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.settings_fragment, container, false);
        final Context context = getContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);

        final Spinner sSoundFont = view.findViewById(R.id.SSoundFont);
        String soundfont = preferences.getString("soundfont", null);
        GeneralComponents.initViews(GeneralComponents.Type.SOUNDFONT, view.findViewById(R.id.SoundFontToolbox), sSoundFont, soundfont, DefaultVersion.SOUNDFONT);
        view.findViewById(R.id.BTSoundFontTest).setOnClickListener((v) -> (new SoundFontTestDialog(context, sSoundFont.getSelectedItem().toString())).show());

        final Spinner sMIDIInputDevice = view.findViewById(R.id.SMIDIInputDevice);
        String midiInputDevice = preferences.getString("midi_input_device", "auto");
        loadMIDIInputDeviceSpinner(sMIDIInputDevice, midiInputDevice);

        final Spinner sBox64Version = view.findViewById(R.id.SBox64Version);
        String box64Version = preferences.getString("box64_version", null);
        GeneralComponents.initViews(GeneralComponents.Type.BOX64, view.findViewById(R.id.Box64Toolbox), sBox64Version, box64Version, DefaultVersion.BOX64);

        final Spinner sBox64Preset = view.findViewById(R.id.SBox64Preset);
        loadBox64PresetSpinner(view, sBox64Preset);

        final RadioGroup rgAppTheme = view.findViewById(R.id.RGAppTheme);
        final CheckBox reduceMotion = view.findViewById(R.id.CBReduceMotion);
        reduceMotion.setChecked(preferences.getBoolean(WorkspaceMotion.REDUCE_MOTION, false));
        final int oldAppThemeId = preferences.getInt("app_theme", APP_THEME_DEFAULT) == APP_THEME_DARK ? R.id.RBDark : R.id.RBLight;
        rgAppTheme.check(oldAppThemeId);
        final int oldPalette = PremiumAppearance.selection(context, PremiumAppearance.PALETTE, R.array.premium_palette_names);
        final int oldMark = PremiumAppearance.selection(context, PremiumAppearance.MARK, R.array.premium_mark_names);
        final int[] appearance = {oldPalette, oldMark};
        final Spinner motion = view.findViewById(R.id.SPremiumMotion);
        motion.setSelection(WorkspaceMotion.intensity(context));
        for (int choice = 0; choice < 2; choice++) {
            final int slot = choice;
            final boolean logos = slot == 1;
            final String[] names = getResources().getStringArray(logos ? R.array.premium_mark_names : R.array.premium_palette_names);
            final TextView pick = view.findViewById(logos ? R.id.BTPremiumLogo : R.id.BTPremiumTheme);
            final int format = logos ? R.string.premium_logo_choice : R.string.premium_theme_choice;
            pick.setText(getString(format, names[appearance[slot]]));
            pick.setOnClickListener(v -> AppearanceGallery.show(context, logos,
                    rgAppTheme.getCheckedRadioButtonId() == R.id.RBDark, appearance[slot], index -> {
                        int mode = rgAppTheme.getCheckedRadioButtonId() == R.id.RBDark ? APP_THEME_DARK : APP_THEME_LIGHT;
                        if (index == appearance[slot] && (logos || mode == preferences.getInt("app_theme", APP_THEME_DEFAULT))) return;
                        SharedPreferences.Editor changes = preferences.edit();
                        changes.putInt(logos ? PremiumAppearance.MARK : PremiumAppearance.PALETTE, index);
                        if (!logos) changes.putInt("app_theme", mode);
                        if (changes.commit()) {
                            appearance[slot] = index;
                            if (isAdded()) requireActivity().recreate();
                        }
                    }));
            WorkspaceMotion.press(pick);
        }

        View pinBrand = view.findViewById(R.id.BTPinBrand);
        if (PremiumAppearance.canPin(context)) {
            pinBrand.setVisibility(View.VISIBLE);
            pinBrand.setOnClickListener(v -> {
                if (!PremiumAppearance.pin(context, appearance[1])) {
                    android.widget.Toast.makeText(context, R.string.premium_pin_not_available, android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            WorkspaceMotion.press(pinBrand);
        }

        final CheckBox cbMoveCursorToTouchpoint = view.findViewById(R.id.CBMoveCursorToTouchpoint);
        cbMoveCursorToTouchpoint.setChecked(preferences.getBoolean("move_cursor_to_touchpoint", true));

        final CheckBox cbCapturePointerOnExternalMouse = view.findViewById(R.id.CBCapturePointerOnExternalMouse);
        cbCapturePointerOnExternalMouse.setChecked(preferences.getBoolean("capture_pointer_on_external_mouse", true));

        final CheckBox cbOpenAndroidBrowserFromWine = view.findViewById(R.id.CBOpenAndroidBrowserFromWine);
        cbOpenAndroidBrowserFromWine.setChecked(preferences.getBoolean("open_android_browser_from_wine", true));

        final CheckBox cbUseAndroidClipboardOnWine = view.findViewById(R.id.CBUseAndroidClipboardOnWine);
        cbUseAndroidClipboardOnWine.setChecked(preferences.getBoolean("use_android_clipboard_on_wine", false));

        final CheckBox cbEnableBackgroundWakelock = view.findViewById(R.id.CBEnableBackgroundWakelock);
        cbEnableBackgroundWakelock.setChecked(preferences.getBoolean("enable_background_wakelock", false));

        final CheckBox cbEnableBackgroundProtection = view.findViewById(R.id.CBEnableBackgroundProtection);
        cbEnableBackgroundProtection.setChecked(preferences.getBoolean("enable_background_protection", false));
        cbEnableBackgroundProtection.setOnCheckedChangeListener((buttonView, isChecked) -> {
            cbEnableBackgroundWakelock.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            if (!isChecked) cbEnableBackgroundWakelock.setChecked(false);

            if (isChecked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    // We force a temporary notification channel so that the notification permission request window appears on APIs 33+
                    String tempId = "permission_trigger";
                    NotificationUtils.getInstance(getContext().getApplicationContext()).createNotificationChannel(context, tempId, "Permission Trigger", NotificationManager.IMPORTANCE_LOW);
//                    NotificationUtils.getInstance(getContext().getApplicationContext()).createNotificationChannel(); // Create the foreground notification channel.

                    // And delete the channel after 1 second.
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                        if (nm != null) nm.deleteNotificationChannel(tempId);
                    }, 1000);
                }
            }
        });
        cbEnableBackgroundWakelock.setVisibility(cbEnableBackgroundProtection.isChecked() ? View.VISIBLE : View.GONE);

        final CheckBox cbSaveMemOnRunFromSteam = view.findViewById(R.id.CBSaveMemOnRunFromSteam);
        cbSaveMemOnRunFromSteam.setChecked(preferences.getBoolean("save_mem_on_run_from_steam", true));

        final CheckBox cbEnableWineDebug = view.findViewById(R.id.CBEnableWineDebug);
        cbEnableWineDebug.setChecked(preferences.getBoolean("enable_wine_debug", false));

        final ArrayList<String> wineDebugChannels = new ArrayList<>(Arrays.asList(preferences.getString("wine_debug_channels", DEFAULT_WINE_DEBUG_CHANNELS).split(",")));
        loadWineDebugChannels(view, wineDebugChannels);

        final Spinner sBox64Logs = view.findViewById(R.id.SBox64Logs);
        sBox64Logs.setSelection(preferences.getInt("box64_logs", 0));

        final CheckBox cbSaveLogsToFile = view.findViewById(R.id.CBSaveLogsToFile);
        cbSaveLogsToFile.setChecked(preferences.getBoolean("save_logs_to_file", false));

        final EditText etLogFile = view.findViewById(R.id.ETLogFile);
        final String defaultLogPath = LogView.getLogFile().getPath();
        etLogFile.setText(preferences.getString("log_file", defaultLogPath));
        etLogFile.setVisibility(cbSaveLogsToFile.isChecked() ? View.VISIBLE : View.GONE);
        cbSaveLogsToFile.setOnCheckedChangeListener((buttonView, isChecked) -> etLogFile.setVisibility(isChecked ? View.VISIBLE : View.GONE));

        final SeekBar sbCursorSpeed = view.findViewById(R.id.SBCursorSpeed);
        sbCursorSpeed.setValue(preferences.getFloat("cursor_speed", 1.0f) * 100);

        final SeekBar sbCursorSize = view.findViewById(R.id.SBCursorSize);
        sbCursorSize.setValue(preferences.getFloat("cursor_scale", 1.0f) * 100);

        final ColorPickerView cpvCursorColor = view.findViewById(R.id.CPVCursorColor);
        cpvCursorColor.setPalette(0xffffff, 0x263547, 0x3478b9, 0x39afa0, 0x64a878, 0xe9b967, 0x5aa9e6, 0xf08b8b);
        cpvCursorColor.setColor(preferences.getInt("cursor_color", 0xffffff));

        final Spinner sGamepadModel = view.findViewById(R.id.SGamepadModel);
        loadGamepadModelSpinner(sGamepadModel);

        final Spinner sWineVersion = view.findViewById(R.id.SWineVersion);
        loadWineVersionSpinner(view, sWineVersion);

        final Spinner sLanguage = view.findViewById(R.id.SLanguage);
        sLanguage.setSelection(LocaleHelper.getLocaleIndex(context));
        final int oldLCIndex = sLanguage.getSelectedItemPosition();

        view.findViewById(R.id.BTReinstallSystemFiles).setOnClickListener((v) -> {
            ContentDialog.confirm(context, R.string.do_you_want_to_reinstall_system_files, () -> RootFSInstaller.install((MainActivity)getActivity()));
        });

        loadGamepadPlayerConfigs(view);

        if (MainActivity.DEBUG_MODE) {
            view.findViewById(R.id.LLWineInstallation).setVisibility(View.VISIBLE);
        }

        view.findViewById(R.id.BTConfirm).setOnClickListener((v) -> {
            SharedPreferences.Editor editor = preferences.edit();
            editor.putString("soundfont", sSoundFont.getSelectedItem().toString());
            editor.putString("box64_version", StringUtils.parseIdentifier(sBox64Version.getSelectedItem()));
            editor.putString("box64_preset", Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
            editor.putBoolean("move_cursor_to_touchpoint", cbMoveCursorToTouchpoint.isChecked());
            editor.putBoolean("capture_pointer_on_external_mouse", cbCapturePointerOnExternalMouse.isChecked());
            editor.putFloat("cursor_speed", sbCursorSpeed.getValue() / 100.0f);
            editor.putFloat("cursor_scale", sbCursorSize.getValue() / 100.0f);
            editor.putInt("cursor_color", cpvCursorColor.getColor());
            editor.putBoolean("enable_wine_debug", cbEnableWineDebug.isChecked());
            editor.putInt("box64_logs", sBox64Logs.getSelectedItemPosition());
            editor.putBoolean("save_logs_to_file", cbSaveLogsToFile.isChecked());
            editor.putBoolean("open_android_browser_from_wine", cbOpenAndroidBrowserFromWine.isChecked());
            editor.putBoolean("use_android_clipboard_on_wine", cbUseAndroidClipboardOnWine.isChecked());
            editor.putBoolean("enable_background_protection", cbEnableBackgroundProtection.isChecked());
            editor.putBoolean("enable_background_wakelock", cbEnableBackgroundWakelock.isChecked());
            editor.putBoolean("save_mem_on_run_from_steam", cbSaveMemOnRunFromSteam.isChecked());
            putGamepadPlayerConfigs(view, editor);

            GamepadHandler.GamepadModel gamepadModel = (GamepadHandler.GamepadModel)sGamepadModel.getAdapter().getItem(sGamepadModel.getSelectedItemPosition());
            if (gamepadModel.vendorId > 1 && gamepadModel.productId > 1) {
                editor.putString("gamepad_model", gamepadModel.identifier());
            }
            else editor.remove("gamepad_model");

            editor.putBoolean(WorkspaceMotion.REDUCE_MOTION, reduceMotion.isChecked());
            editor.putInt(PremiumAppearance.PALETTE, appearance[0]);
            editor.putInt(PremiumAppearance.MARK, appearance[1]);
            editor.putInt(WorkspaceMotion.INTENSITY, motion.getSelectedItemPosition());
            int newAppThemeId = rgAppTheme.getCheckedRadioButtonId();
            editor.putInt("app_theme", newAppThemeId == R.id.RBLight ? APP_THEME_LIGHT : APP_THEME_DARK);

            int newLCIndex = sLanguage.getSelectedItemPosition();
            editor.putInt("lc_index", newLCIndex);
            boolean restartApp = oldLCIndex != newLCIndex || oldAppThemeId != newAppThemeId
                    || oldPalette != appearance[0] || oldMark != appearance[1];

            int midiInputDevicePosition = sMIDIInputDevice.getSelectedItemPosition();
            if (sMIDIInputDevice.isEnabled()) {
                editor.putString("midi_input_device", midiInputDevicePosition == 0 ? "none" :
                        (midiInputDevicePosition == 1 ? "auto" : sMIDIInputDevice.getSelectedItem().toString()));
            }

            String logPath = etLogFile.getText().toString().trim();
            if (!logPath.equals(defaultLogPath) && !logPath.isEmpty()) {
                editor.putString("log_file", logPath);
            }
            else editor.remove("log_file");

            if (!wineDebugChannels.isEmpty()) {
                editor.putString("wine_debug_channels", String.join(",", wineDebugChannels));
            }
            else if (preferences.contains("wine_debug_channels")) editor.remove("wine_debug_channels");

            if (editor.commit()) {
                if (!restartApp) {
                    MainActivity activity = (MainActivity)getActivity();
                    if (activity != null) {
                        WorkspaceMotion.confirmed(view, R.string.workspace_settings_saved);
                        activity.goHome();
                    }
                }
                else {
                    Activity activity = getActivity();
                    if (activity != null) activity.recreate();
                }
            }
        });

        // ===== Settings category rail (reference pattern) =====
        final ScrollView settingsScroll = view.findViewById(R.id.SettingsScroll);
        final int[] sectionIds = new int[] {
            R.id.SectionMouse, R.id.SectionControllers, R.id.SectionSound,
            R.id.SectionSystem, R.id.SectionAdvanced, R.id.SectionWallpaper};
        final int[] railIds = new int[] {
            R.id.RailMouse, R.id.RailControllers, R.id.RailSound,
            R.id.RailSystem, R.id.RailAdvanced, R.id.RailWallpaper};
        CheckBox staticWallpaper = view.findViewById(R.id.CBStaticWallpaper);
        staticWallpaper.setChecked(preferences.getBoolean(MainActivity.STATIC_WALLPAPER, false));
        staticWallpaper.setOnCheckedChangeListener((button, checked) ->
                preferences.edit().putBoolean(MainActivity.STATIC_WALLPAPER, checked).apply());
        updateSettingsTabs(view, railIds, Math.min(selectedSection, railIds.length - 1));
        for (int i = 0; i < railIds.length; i++) {
            final int index = i;
            View tab = view.findViewById(railIds[i]);
            WorkspaceMotion.press(tab);
            tab.setOnClickListener(v -> {
                updateSettingsTabs(view, railIds, index);
                int y = view.findViewById(sectionIds[index]).getTop();
                if (WorkspaceMotion.enabled(context)) settingsScroll.smoothScrollTo(0, y);
                else settingsScroll.scrollTo(0, y);
            });
        }
        final boolean[] revealed = {true, false, false, false, false, false};
        settingsScroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            int section = 0;
            for (int i = 1; i < sectionIds.length; i++) {
                if (view.findViewById(sectionIds[i]).getTop() <= y + 24) section = i;
            }
            if (!settingsScroll.canScrollVertically(1) && y > 0) section = sectionIds.length - 1;
            if (selectedSection != section) updateSettingsTabs(view, railIds, section);
            if (!revealed[section]) {
                revealed[section] = true;
                WorkspaceMotion.reveal(view.findViewById(sectionIds[section]));
            }
        });
        WorkspaceMotion.press(view.findViewById(R.id.BTConfirm));

        wallpaperPreview = view.findViewById(R.id.WallpaperPreview);
        wallpaperPreview.setImageLimit(640);
        wallpaperPreview.setPosterFallbackListener(reason -> {
            if (!wallpaperBusy && wallpaperPreview != null) {
                wallpaperMessage = reason;
                updateWallpaperControls(getView());
            }
        });
        LinearLayout columns = view.findViewById(R.id.WallpaperColumns);
        columns.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right <= left) return;
            boolean stacked = right - left < com.oblivion.os.core.UnitUtils.dpToPx(376);
            int orientation = stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
            if (orientation == columns.getOrientation()) return;
            columns.setOrientation(orientation);
            columns.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(stacked ? -1 : 0, -2, stacked ? 0 : 1));
            LinearLayout.LayoutParams actions = new LinearLayout.LayoutParams(stacked ? -1 : 0, -2, stacked ? 0 : 1.15f);
            if (stacked) actions.topMargin = (int)com.oblivion.os.core.UnitUtils.dpToPx(8);
            else actions.setMarginStart((int)com.oblivion.os.core.UnitUtils.dpToPx(12));
            columns.getChildAt(1).setLayoutParams(actions);
        });
        String savedWallpaper = preferences.getString(HomeWallpaperStore.KEY_URI, "");
        wallpaperUri = savedWallpaper.isEmpty() ? null : Uri.parse(savedWallpaper);
        wallpaperType = wallpaperUri == null ? HomeWallpaperStore.TYPE_DEFAULT
                : preferences.getInt(HomeWallpaperStore.KEY_TYPE, HomeWallpaperStore.TYPE_DEFAULT);
        wallpaperDim = HomeWallpaperStore.clampDim(preferences.getInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.DEFAULT_DIM));
        wallpaperBlur = HomeWallpaperStore.clampBlur(preferences.getInt(HomeWallpaperStore.KEY_BLUR, HomeWallpaperStore.DEFAULT_BLUR));
        if (savedInstanceState != null && savedInstanceState.containsKey("wallpaper_draft_dim")) {
            wallpaperUri = savedInstanceState.getParcelable("wallpaper_draft_uri");
            wallpaperType = savedInstanceState.getInt("wallpaper_draft_type");
            wallpaperDim = HomeWallpaperStore.clampDim(savedInstanceState.getInt("wallpaper_draft_dim"));
            wallpaperBlur = HomeWallpaperStore.clampBlur(savedInstanceState.getInt("wallpaper_draft_blur", wallpaperBlur));
        }
        final Context app = context.getApplicationContext();
        final Uri currentDraft = wallpaperUri;
        videoNeedsPreview = wallpaperType == HomeWallpaperStore.TYPE_VIDEO && WallpaperMedia.needsVideoPreview(app, currentDraft);
        WallpaperMedia.IMPORT.execute(() -> WallpaperMedia.pruneDrafts(app, currentDraft));
        final SeekBar sbWallpaperDim = view.findViewById(R.id.SBWallpaperDim);
        sbWallpaperDim.setValue(wallpaperDim);
        sbWallpaperDim.setOnValueChangeListener((seekBar, value) -> {
            wallpaperDim = HomeWallpaperStore.clampDim(Math.round(value));
            wallpaperMessage = 0;
            updateWallpaperControls(view);
        });
        final android.widget.SeekBar sbWallpaperBlur = view.findViewById(R.id.SBWallpaperBlur);
        sbWallpaperBlur.setProgress(wallpaperBlur);
        sbWallpaperBlur.setKeyProgressIncrement(5);
        sbWallpaperBlur.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                wallpaperBlur = HomeWallpaperStore.clampBlur(progress);
                wallpaperMessage = 0;
                updateWallpaperControls(view);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) { seekBar.requestFocus(); }
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        updateWallpaperControls(view);
        view.findViewById(R.id.BTWallpaperImage).setOnClickListener(v -> startWallpaperPicker(HomeWallpaperStore.TYPE_IMAGE));
        view.findViewById(R.id.BTWallpaperVideo).setOnClickListener(v -> startWallpaperPicker(HomeWallpaperStore.TYPE_VIDEO));
        view.findViewById(R.id.BTWallpaperPreview).setOnClickListener(v -> showWallpaperPreview());
        view.findViewById(R.id.BTWallpaperApply).setOnClickListener(v -> applyWallpaper());
        view.findViewById(R.id.BTWallpaperReset).setOnClickListener(v -> {
            discardWallpaperDraft(wallpaperUri);
            wallpaperUri = null;
            videoNeedsPreview = false;
            wallpaperType = HomeWallpaperStore.TYPE_DEFAULT;
            wallpaperDim = HomeWallpaperStore.DEFAULT_DIM;
            wallpaperBlur = HomeWallpaperStore.DEFAULT_BLUR;
            wallpaperMessage = 0;
            sbWallpaperDim.setValue(wallpaperDim);
            sbWallpaperBlur.setProgress(wallpaperBlur);
            updateWallpaperControls(view);
        });

        return view;
    }

    private void loadGamepadModelSpinner(Spinner sGamepadModel) {
        final Context context = getContext();
        ArrayList<GamepadHandler.GamepadModel> gamepadModels = GamepadHandler.loadGamepadModels(context);

        String selectedModel = preferences.getString("gamepad_model", "");
        int selectedPosition = 0;
        for (int i = 0; i < gamepadModels.size(); i++) {
            if (gamepadModels.get(i).identifier().equals(selectedModel)) {
                selectedPosition = i;
                break;
            }
        }

        sGamepadModel.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, gamepadModels));
        sGamepadModel.setSelection(selectedPosition);
    }

    private void loadBox64PresetSpinner(View view, final Spinner sBox64Preset) {
        final Context context = getContext();

        Runnable updateSpinner = () -> {
            Box64PresetManager.loadSpinner(sBox64Preset, preferences.getString("box64_preset", Box64Preset.DEFAULT));
        };

        updateSpinner.run();

        view.findViewById(R.id.BTAddBox64Preset).setOnClickListener((v) -> {
            Box64EditPresetDialog dialog = new Box64EditPresetDialog(context, null);
            dialog.setOnConfirmCallback(updateSpinner);
            dialog.show();
        });
        view.findViewById(R.id.BTEditBox64Preset).setOnClickListener((v) -> {
            Box64EditPresetDialog dialog = new Box64EditPresetDialog(context, Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
            dialog.setOnConfirmCallback(updateSpinner);
            dialog.show();
        });
        view.findViewById(R.id.BTDuplicateBox64Preset).setOnClickListener((v) -> {
            Box64PresetManager.duplicatePreset(context, Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
            updateSpinner.run();
            sBox64Preset.setSelection(sBox64Preset.getCount()-1);
        });
        view.findViewById(R.id.BTRemoveBox64Preset).setOnClickListener((v) -> {
            final String presetId = Box64PresetManager.getSpinnerSelectedId(sBox64Preset);
            if (!presetId.startsWith(Box64Preset.CUSTOM)) {
                AppUtils.showToast(context, R.string.you_cannot_remove_this_preset);
                return;
            }
            ContentDialog.confirm(context, R.string.do_you_want_to_remove_this_preset, () -> {
                Box64PresetManager.removePreset(context, presetId);
                updateSpinner.run();
            });
        });
    }

    private void removeInstalledWine(WineInfo wineInfo, Runnable onSuccess) {
        final Activity activity = getActivity();
        if (activity == null) return;
        ContainerManager manager = new ContainerManager(activity);

        ArrayList<Container> containers = manager.getContainers();
        for (Container container : containers) {
            if (container.getWineVersion().equals(wineInfo.identifier())) {
                AppUtils.showToast(activity, R.string.unable_to_remove_this_wine_version);
                return;
            }
        }

        File installedWineDir = RootFS.find(activity).getInstalledWineDir();
        File wineDir = new File(wineInfo.path);
        File containerPatternFile = new File(installedWineDir, "container-pattern-"+wineInfo.fullVersion()+".tzst");

        if (!wineDir.isDirectory() || !containerPatternFile.isFile()) {
            AppUtils.showToast(activity, R.string.unable_to_remove_this_wine_version);
            return;
        }

        preloaderDialog.show(R.string.removing_wine);
        Executors.newSingleThreadExecutor().execute(() -> {
            FileUtils.delete(wineDir);
            FileUtils.delete(containerPatternFile);
            preloaderDialog.closeOnUiThread();
            if (onSuccess != null) activity.runOnUiThread(onSuccess);
        });
    }

    private void loadWineVersionSpinner(final View view, final Spinner sWineVersion) {
        Context context = getContext();
        final ArrayList<WineInfo> wineInfos = WineInstaller.getInstalledWineInfos(context);
        sWineVersion.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, wineInfos));

        view.findViewById(R.id.BTInstallWine).setOnClickListener((v) -> selectWineFileForInstall());
        view.findViewById(R.id.BTRemoveWine).setOnClickListener((v) -> {
            WineInfo wineInfo = wineInfos.get(sWineVersion.getSelectedItemPosition());
            if (wineInfo != WineInfo.MAIN_WINE_INFO) {
                ContentDialog.confirm(getContext(), R.string.do_you_want_to_remove_this_wine_version, () -> {
                    removeInstalledWine(wineInfo, () -> loadWineVersionSpinner(view, sWineVersion));
                });
            }
        });
    }

    private void selectWineFileForInstall() {
        final Context context = getContext();
        selectWineFileCallback = (uri) -> {
            preloaderDialog.show(R.string.preparing_installation);
            View editor = getView();
            Handler ui = new Handler(Looper.getMainLooper());
            WineInstaller.prepareWineInstallAsync(context, uri, info -> ui.post(() -> {
                preloaderDialog.close();
                if (editor == null || getView() != editor || !isResumed()) {
                    discardWineInstall(info, context);
                    return;
                }
                if (info == null) AppUtils.showToast(context, R.string.unable_to_install_wine);
                else showWineInstallDialog(info);
            }));
        };

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        FragmentActivity hostActivity = getActivity();
        if (hostActivity != null) hostActivity.startActivityFromFragment(this, intent, MainActivity.OPEN_FILE_REQUEST_CODE);
    }

    private void installWine(final WineInfo wineInfo) {
        Context context = getContext();
        File installedWineDir = RootFS.find(context).getInstalledWineDir();

        File wineDir = new File(installedWineDir, wineInfo.identifier());
        if (wineDir.isDirectory()) {
            discardWineInstall(wineInfo, context);
            AppUtils.showToast(context, R.string.unable_to_install_wine);
            return;
        }

        Intent intent = new Intent(context, XServerDisplayActivity.class);
        intent.putExtra("generate_wineprefix", true);
        intent.putExtra("wine_info", wineInfo);
        context.startActivity(intent);
    }

    private void showWineInstallDialog(final WineInfo wineInfo) {
        Context context = getContext();
        ContentDialog dialog = new ContentDialog(context, R.layout.wine_install_dialog);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setTitle(R.string.install_wine);
        dialog.setIcon(R.drawable.icon_wine);

        EditText etVersion = dialog.findViewById(R.id.ETVersion);
        etVersion.setText("Wine "+wineInfo.version+(wineInfo.subversion != null ? " ("+wineInfo.subversion+")" : ""));

        final EditText etSize = dialog.findViewById(R.id.ETSize);
        final AtomicLong totalSizeRef = new AtomicLong();
        FileUtils.getSizeAsync(new File(wineInfo.path), (size) -> {
            totalSizeRef.addAndGet(size);
            etSize.post(() -> etSize.setText(StringUtils.formatBytes(totalSizeRef.get())));
        });

        dialog.setOnConfirmCallback(() -> installWine(wineInfo));
        dialog.setOnCancelCallback(() -> discardWineInstall(wineInfo, context));
        dialog.show();
    }

    private static void discardWineInstall(WineInfo info, Context context) {
        if (info == null) return;
        Context app = context.getApplicationContext();
        new Thread(() -> WineInstaller.discardStaging(RootFS.find(app), info), "wine-installer-cleanup").start();
    }

    @Override public void onResume() {
        super.onResume();
        View view = getView();
        if (view != null) {
            Spinner versions = view.findViewById(R.id.SWineVersion);
            if (versions.getCount() != WineInstaller.getInstalledWineInfos(requireContext()).size()) {
                loadWineVersionSpinner(view, versions);
            }
        }
    }

    private void loadWineDebugChannels(final View view, final ArrayList<String> debugChannels) {
        final Context context = getContext();
        LinearLayout container = view.findViewById(R.id.LLWineDebugChannels);
        container.removeAllViews();

        LayoutInflater inflater = LayoutInflater.from(context);
        View itemView = inflater.inflate(R.layout.wine_debug_channel_list_item, container, false);
        itemView.findViewById(R.id.TextView).setVisibility(View.GONE);
        itemView.findViewById(R.id.BTRemove).setVisibility(View.GONE);

        View addButton = itemView.findViewById(R.id.BTAdd);
        addButton.setVisibility(View.VISIBLE);
        addButton.setOnClickListener((v) -> {
            JSONArray jsonArray = null;
            try {
                jsonArray = new JSONArray(FileUtils.readString(context, "wine_debug_channels.json"));
            }
            catch (JSONException e) {}

            final String[] items = ArrayUtils.toStringArray(jsonArray);
            ContentDialog.showSelectionList(context, R.string.wine_debug_channel, items, true, (selectedPositions) -> {
                for (int selectedPosition : selectedPositions) if (!debugChannels.contains(items[selectedPosition])) debugChannels.add(items[selectedPosition]);
                loadWineDebugChannels(view, debugChannels);
            });
        });

        View resetButton = itemView.findViewById(R.id.BTReset);
        resetButton.setVisibility(View.VISIBLE);
        resetButton.setOnClickListener((v) -> {
            debugChannels.clear();
            debugChannels.addAll(Arrays.asList(DEFAULT_WINE_DEBUG_CHANNELS.split(",")));
            loadWineDebugChannels(view, debugChannels);
        });
        container.addView(itemView);

        for (int i = 0; i < debugChannels.size(); i++) {
            itemView = inflater.inflate(R.layout.wine_debug_channel_list_item, container, false);
            TextView textView = itemView.findViewById(R.id.TextView);
            textView.setText(debugChannels.get(i));
            final int index = i;
            itemView.findViewById(R.id.BTRemove).setOnClickListener((v) -> {
                debugChannels.remove(index);
                loadWineDebugChannels(view, debugChannels);
            });
            container.addView(itemView);
        }
    }

    // RootFS refreshes may replace active binaries, not the user's component choices.
    // A missing selection already uses DefaultVersion.BOX64 in Settings and the launcher.
    public static void invalidateAppliedComponentVersions(AppCompatActivity activity) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        SharedPreferences.Editor editor = preferences.edit();
        editor.remove("current_box64_version");
        editor.remove("current_graphics_driver");
        editor.apply();
    }

    private void loadMIDIInputDeviceSpinner(final Spinner sMIDIInputDevice, final String selectedValue) {
        Context context = sMIDIInputDevice.getContext();
        MidiManager mm = (MidiManager)context.getSystemService(Context.MIDI_SERVICE);
        MidiDeviceInfo[] infos = mm == null ? new MidiDeviceInfo[0] : mm.getDevices();

        // Some Android images/devices do not expose the optional MIDI service.
        // They can still use the rest of Settings without changing saved MIDI preferences.
        sMIDIInputDevice.setEnabled(mm != null);
        if (mm != null && midiDeviceCallback == null) {
            midiManager = mm;
            midiDeviceCallback = new MidiManager.DeviceCallback() {
                @Override
                public void onDeviceAdded(MidiDeviceInfo device) {
                    if (midiDeviceCallback == this) loadMIDIInputDeviceSpinner(sMIDIInputDevice, selectedValue);
                }

                @Override
                public void onDeviceRemoved(MidiDeviceInfo device) {
                    if (midiDeviceCallback == this) loadMIDIInputDeviceSpinner(sMIDIInputDevice, selectedValue);
                }
            };
            mm.registerDeviceCallback(midiDeviceCallback, new Handler(Looper.getMainLooper()));
        }

        ArrayList<String> items = new ArrayList<>();
        items.add(context.getString(R.string.none));
        items.add(context.getString(R.string.auto));

        for (MidiDeviceInfo info : infos) {
            if (info.getOutputPortCount() > 0) {
                Bundle properties = info.getProperties();
                items.add(properties.getString(MidiDeviceInfo.PROPERTY_NAME));
            }
        }

        sMIDIInputDevice.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, items));

        if (selectedValue.equals("none")) {
            sMIDIInputDevice.setSelection(0, false);
        }
        else if (selectedValue.equals("auto") || !AppUtils.setSpinnerSelectionFromValue(sMIDIInputDevice, selectedValue)) {
            sMIDIInputDevice.setSelection(1, false);
        }
    }

    private void loadGamepadPlayerConfigs(View view) {
        LinearLayout container = view.findViewById(R.id.LLGamepadPlayer);
        view.findViewById(R.id.BTResetGamepadPlayerConfigs).setOnClickListener((v) -> {
            ContentDialog.confirm(v.getContext(), R.string.do_you_want_to_reset_configurations, () -> {
                for (int i = 0; i < container.getChildCount(); i++) container.getChildAt(i).setTag("");
            });
        });

        for (int i = 0; i < container.getChildCount(); i++) {
            final View child = container.getChildAt(i);
            child.setTag(preferences.getString("gamepad_player"+i, ""));
            final byte slot = (byte)i;
            child.setContentDescription(getString(R.string.player) + " #" + (slot + 1));
            child.setOnClickListener((v) -> (new GamepadPlayerConfigDialog(child, slot)).show());
        }
    }

    private void putGamepadPlayerConfigs(View view, SharedPreferences.Editor editor) {
        LinearLayout container = view.findViewById(R.id.LLGamepadPlayer);
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            String config = child.getTag().toString();
            String key = "gamepad_player"+i;
            if (!config.isEmpty()) {
                editor.putString(key, child.getTag().toString());
            }
            else editor.remove(key);
        }
    }

    private void updateSettingsTabs(View root, int[] ids, int selected) {
        selectedSection = selected;
        for (int i = 0; i < ids.length; i++) root.findViewById(ids[i]).setSelected(i == selected);
        View tab = root.findViewById(ids[selected]);
        android.widget.ScrollView tabs = root.findViewById(R.id.SettingsTabs);
        View marker = root.findViewById(R.id.SettingsTabMarker);
        tabs.post(() -> {
            if (selectedSection != selected) return;
            int center = tab.getTop() + tab.getHeight() / 2;
            int y = Math.max(0, center - tabs.getHeight() / 2);
            int markerY = center - marker.getHeight() / 2;
            marker.animate().cancel();
            if (WorkspaceMotion.enabled(root.getContext()) && marker.getTag() != null) {
                tabs.smoothScrollTo(0, y);
                marker.animate().translationY(markerY).setDuration(WorkspaceMotion.duration(root.getContext(), 160)).start();
            } else {
                tabs.scrollTo(0, y);
                marker.setTranslationY(markerY);
            }
            marker.setTag(Boolean.TRUE);
        });
    }

    private boolean hasWallpaperChanges() {
        String uri = wallpaperUri != null ? wallpaperUri.toString() : "";
        return !uri.equals(preferences.getString(HomeWallpaperStore.KEY_URI, ""))
                || wallpaperType != preferences.getInt(HomeWallpaperStore.KEY_TYPE, HomeWallpaperStore.TYPE_DEFAULT)
                || wallpaperDim != HomeWallpaperStore.clampDim(preferences.getInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.DEFAULT_DIM))
                || wallpaperBlur != HomeWallpaperStore.clampBlur(preferences.getInt(HomeWallpaperStore.KEY_BLUR, HomeWallpaperStore.DEFAULT_BLUR));
    }

    private void updateWallpaperControls(View root) {
        if (wallpaperPreview == null || root == null) return;
        wallpaperPreview.setSource(wallpaperUri, wallpaperType);
        wallpaperPreview.setDimPercent(wallpaperDim);
        wallpaperPreview.setBlurPercent(wallpaperBlur);
        TextView value = root.findViewById(R.id.TVWallpaperBlurValue);
        value.setText(getString(R.string.wallpaper_blur_value, wallpaperBlur));
        TextView status = root.findViewById(R.id.TVWallpaperState);
        boolean changed = hasWallpaperChanges();
        status.setText(wallpaperBusy ? (wallpaperSaving ? R.string.wallpaper_saving : R.string.wallpaper_working)
                : wallpaperMessage != 0 ? wallpaperMessage : videoNeedsPreview ? R.string.wallpaper_video_verify_first
                : changed ? R.string.wallpaper_ready
                : wallpaperType == HomeWallpaperStore.TYPE_VIDEO ? R.string.wallpaper_video_active
                : wallpaperType == HomeWallpaperStore.TYPE_IMAGE ? R.string.wallpaper_image_active : R.string.wallpaper_default_active);
        if (wallpaperBusy && !wallpaperSaving && wallpaperProgress >= -1) {
            status.setText(wallpaperProgress < 0 ? getString(R.string.wallpaper_preparing)
                    : getString(R.string.wallpaper_preparing_progress, wallpaperProgress));
        }
        root.findViewById(R.id.BTWallpaperApply).setEnabled(!wallpaperBusy && changed && !videoNeedsPreview);
        for (int control : new int[]{R.id.BTWallpaperImage, R.id.BTWallpaperVideo, R.id.BTWallpaperPreview,
                R.id.BTWallpaperReset, R.id.SBWallpaperDim, R.id.SBWallpaperBlur}) {
            root.findViewById(control).setEnabled(!wallpaperBusy);
        }
    }

    private void discardWallpaperDraft(Uri draft) {
        Context context = getContext();
        if (context == null || draft == null) return;
        Context app = context.getApplicationContext();
        WallpaperMedia.IMPORT.execute(() -> WallpaperMedia.discardDraft(app, draft));
    }

    private void stageWallpaper(Uri uri, int type) {
        final Context app = requireContext().getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        final int operation = ++wallpaperOperation;
        wallpaperBusy = true;
        wallpaperProgress = -2;
        final java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        wallpaperImportCancelled = cancelled;
        wallpaperMessage = 0;
        updateWallpaperControls(getView());
        WallpaperMedia.IMPORT.execute(() -> {
            Uri draft = null;
            int message = 0;
            try {
                draft = WallpaperMedia.importDocument(app, uri, type, new WallpaperMedia.ImportObserver() {
                    @Override public boolean isCancelled() { return cancelled.get(); }
                    @Override public void onProgress(int percent) {
                        ui.post(() -> {
                            if (operation != wallpaperOperation || cancelled.get()) return;
                            wallpaperProgress = percent;
                            updateWallpaperControls(getView());
                        });
                    }
                });
            }
            catch (IOException | RuntimeException | OutOfMemoryError e) {
                message = WallpaperMedia.reportFailure(app, "Import", e);
            }
            final Uri selected = draft;
            final boolean needsPreview = type == HomeWallpaperStore.TYPE_VIDEO && WallpaperMedia.needsVideoPreview(app, selected);
            final int failure = message;
            ui.post(() -> {
                if (operation != wallpaperOperation || wallpaperPreview == null) {
                    WallpaperMedia.IMPORT.execute(() -> WallpaperMedia.discardDraft(app, selected));
                    return;
                }
                wallpaperBusy = false;
                wallpaperImportCancelled = null;
                if (cancelled.get()) {
                    discardWallpaperDraft(selected);
                    wallpaperMessage = R.string.wallpaper_video_cancelled;
                    updateWallpaperControls(getView());
                    return;
                }
                if (selected != null) {
                    discardWallpaperDraft(wallpaperUri);
                    wallpaperUri = selected;
                    videoNeedsPreview = needsPreview;
                    wallpaperType = type;
                }
                wallpaperMessage = failure;
                updateWallpaperControls(getView());
            });
        });
    }

    private void showWallpaperPreview() {
        final ContentDialog dialog = new ContentDialog(requireContext(), R.layout.wallpaper_preview_dialog);
        previewDialog = dialog;
        dialog.setTitle(R.string.wallpaper_preview);
        dialog.enableBackButton();
        dialog.findViewById(R.id.LLBottomBar).setVisibility(View.GONE);
        WallpaperView preview = dialog.findViewById(R.id.DialogWallpaperPreview);
        TextView hint = dialog.findViewById(R.id.TVWallpaperPreviewHint);
        final Uri shown = wallpaperUri;
        final boolean validate = videoNeedsPreview;
        if (wallpaperType != HomeWallpaperStore.TYPE_VIDEO) hint.setVisibility(View.GONE);
        else if (!validate && wallpaperBlur > 0 && android.os.Build.VERSION.SDK_INT < 31) hint.setText(R.string.wallpaper_video_blurred);
        else {
            hint.setText(R.string.wallpaper_video_loading);
            preview.setVideoPreviewResult(playing -> {
                hint.setText(playing ? R.string.wallpaper_video_hint : R.string.wallpaper_video_fallback);
                if (validate && playing && videoNeedsPreview && java.util.Objects.equals(shown, wallpaperUri)) {
                    Context app = requireContext().getApplicationContext();
                    Handler ui = new Handler(Looper.getMainLooper());
                    WallpaperMedia.IMPORT.execute(() -> {
                        boolean verified = WallpaperMedia.confirmVideoPreview(app, shown);
                        ui.post(() -> {
                            if (wallpaperPreview == null || !java.util.Objects.equals(shown, wallpaperUri)) return;
                            videoNeedsPreview = !verified;
                            wallpaperMessage = verified ? 0 : R.string.wallpaper_storage_error;
                            updateWallpaperControls(getView());
                        });
                    });
                } else if (validate && !playing && videoNeedsPreview && java.util.Objects.equals(shown, wallpaperUri)) {
                    wallpaperMessage = R.string.wallpaper_video_previous_kept;
                    updateWallpaperControls(getView());
                }
            });
        }
        preview.setPosterFallbackListener(reason -> {
            hint.setVisibility(View.VISIBLE);
            hint.setText(reason);
        });
        preview.setSource(wallpaperUri, wallpaperType);
        preview.setDimPercent(wallpaperDim);
        preview.setBlurPercent(wallpaperBlur);
        preview.setPlaybackAllowed(true);
        dialog.setOnDismissListener(ignored -> { if (previewDialog == dialog) previewDialog = null; });
        dialog.show();
    }

    private void applyWallpaper() {
        if (wallpaperBusy || !hasWallpaperChanges() || videoNeedsPreview) return;
        final Context app = requireContext().getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        final Uri uri = wallpaperUri;
        final int type = wallpaperType;
        final int dim = wallpaperDim;
        final int blur = wallpaperBlur;
        final int operation = ++wallpaperOperation;
        wallpaperBusy = true;
        wallpaperSaving = true;
        updateWallpaperControls(getView());
        // Once Apply is tapped, finish the transaction even if the pane is closed.
        WallpaperMedia.IMPORT.execute(() -> {
            Uri durable = uri;
            int message = R.string.wallpaper_applied;
            try { durable = WallpaperMedia.apply(app, uri, type, dim, blur); }
            catch (IOException | RuntimeException | OutOfMemoryError e) {
                message = WallpaperMedia.reportFailure(app, "Apply; keeping previous settings", e);
            }
            final Uri result = durable;
            final int status = message;
            ui.post(() -> {
                if (operation != wallpaperOperation || wallpaperPreview == null) return;
                wallpaperBusy = false;
                wallpaperSaving = false;
                wallpaperUri = result;
                wallpaperMessage = status;
                updateWallpaperControls(getView());
                if (status == R.string.wallpaper_applied) Toast.makeText(app, status, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void startWallpaperPicker(int type) {
        requestedWallpaperType = type;
        try { wallpaperPicker.launch(new String[]{type == HomeWallpaperStore.TYPE_VIDEO ? "video/*" : "image/*"}); }
        catch (ActivityNotFoundException e) {
            Toast.makeText(requireContext(), R.string.open_android_file_explorer, Toast.LENGTH_LONG).show();
        }
    }
}
