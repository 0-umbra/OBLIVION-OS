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
    private Callback<Uri> selectWineFileCallback;
    private WallpaperView wallpaperPreview;
    private ContentDialog previewDialog;
    private Uri wallpaperUri;
    private int wallpaperType;
    private int wallpaperDim;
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
    private boolean midiDeviceCallbackRegistered = false;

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
        AppCompatActivity activity = (AppCompatActivity)getActivity();
        if (activity != null && activity.getSupportActionBar() != null) activity.getSupportActionBar().setTitle(R.string.settings);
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

    @Override
    public void onDestroyView() {
        wallpaperOperation++;
        wallpaperBusy = false;
        wallpaperPreview = null;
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
        final int oldAppThemeId = preferences.getInt("app_theme", APP_THEME_LIGHT) == APP_THEME_DARK ? R.id.RBDark : R.id.RBLight;
        rgAppTheme.check(oldAppThemeId);

        final CheckBox cbMoveCursorToTouchpoint = view.findViewById(R.id.CBMoveCursorToTouchpoint);
        cbMoveCursorToTouchpoint.setChecked(preferences.getBoolean("move_cursor_to_touchpoint", false));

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

            int newAppThemeId = rgAppTheme.getCheckedRadioButtonId();
            editor.putInt("app_theme", newAppThemeId == R.id.RBLight ? APP_THEME_LIGHT : APP_THEME_DARK);

            int newLCIndex = sLanguage.getSelectedItemPosition();
            editor.putInt("lc_index", newLCIndex);
            boolean restartApp = oldLCIndex != newLCIndex || oldAppThemeId != newAppThemeId;

            int midiInputDevicePosition = sMIDIInputDevice.getSelectedItemPosition();
            editor.putString("midi_input_device", midiInputDevicePosition == 0 ? "none" :
                                                 (midiInputDevicePosition == 1 ? "auto" : sMIDIInputDevice.getSelectedItem().toString()));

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
                    if (activity != null) activity.selectDestination(R.id.menu_item_containers);
                }
                else {
                    Activity activity = getActivity();
                    if (activity != null) AppUtils.restartActivity(activity);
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
        showSettingsSection(view, sectionIds, railIds, Math.min(selectedSection, sectionIds.length - 1), settingsScroll);
        for (int i = 0; i < railIds.length; i++) {
            final int index = i;
            view.findViewById(railIds[i]).setOnClickListener((v) ->
                showSettingsSection(view, sectionIds, railIds, index, settingsScroll));
        }

        wallpaperPreview = view.findViewById(R.id.WallpaperPreview);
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
        if (savedInstanceState != null && savedInstanceState.containsKey("wallpaper_draft_dim")) {
            wallpaperUri = savedInstanceState.getParcelable("wallpaper_draft_uri");
            wallpaperType = savedInstanceState.getInt("wallpaper_draft_type");
            wallpaperDim = HomeWallpaperStore.clampDim(savedInstanceState.getInt("wallpaper_draft_dim"));
        }
        final SeekBar sbWallpaperDim = view.findViewById(R.id.SBWallpaperDim);
        sbWallpaperDim.setValue(wallpaperDim);
        sbWallpaperDim.setOnValueChangeListener((seekBar, value) -> {
            wallpaperDim = HomeWallpaperStore.clampDim((int)Math.round(value));
            wallpaperPreview.setDimPercent(wallpaperDim);
            updateWallpaperControls(view);
        });
        updateWallpaperControls(view);
        view.findViewById(R.id.BTWallpaperImage).setOnClickListener(v -> startWallpaperPicker(HomeWallpaperStore.TYPE_IMAGE));
        view.findViewById(R.id.BTWallpaperVideo).setOnClickListener(v -> startWallpaperPicker(HomeWallpaperStore.TYPE_VIDEO));
        view.findViewById(R.id.BTWallpaperPreview).setOnClickListener(v -> showWallpaperPreview());
        view.findViewById(R.id.BTWallpaperApply).setOnClickListener(v -> applyWallpaper());
        view.findViewById(R.id.BTWallpaperReset).setOnClickListener(v -> {
            wallpaperUri = null;
            wallpaperType = HomeWallpaperStore.TYPE_DEFAULT;
            wallpaperDim = HomeWallpaperStore.DEFAULT_DIM;
            sbWallpaperDim.setValue(wallpaperDim);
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

    public static void resetPreferenceVersions(AppCompatActivity activity) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        SharedPreferences.Editor editor = preferences.edit();
        editor.putString("box64_version", DefaultVersion.BOX64);
        editor.remove("current_box64_version");
        editor.remove("current_graphics_driver");
        editor.apply();
    }

    private void loadMIDIInputDeviceSpinner(final Spinner sMIDIInputDevice, final String selectedValue) {
        Context context = getContext();
        MidiManager mm = (MidiManager)context.getSystemService(Context.MIDI_SERVICE);
        MidiDeviceInfo[] infos = mm.getDevices();

        if (!midiDeviceCallbackRegistered) {
            midiDeviceCallbackRegistered = true;
            mm.registerDeviceCallback(new MidiManager.DeviceCallback() {
                @Override
                public void onDeviceAdded(MidiDeviceInfo device) {
                    loadMIDIInputDeviceSpinner(sMIDIInputDevice, selectedValue);
                }

                @Override
                public void onDeviceRemoved(MidiDeviceInfo device) {
                    loadMIDIInputDeviceSpinner(sMIDIInputDevice, selectedValue);
                }
            }, new Handler(Looper.getMainLooper()));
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

    /** Shows one settings category (rail item), hides the rest, resets scroll. */
    private void showSettingsSection(View root, int[] sectionIds, int[] railIds, int index, ScrollView scroll) {
        for (int i = 0; i < sectionIds.length; i++) {
            root.findViewById(sectionIds[i]).setVisibility(i == index ? View.VISIBLE : View.GONE);
            root.findViewById(railIds[i]).setSelected(i == index);
        }
        selectedSection = index;
        TextView title = root.findViewById(R.id.TVSettingsSectionTitle);
        int[] titles = {R.string.mouse, R.string.settings_controllers, R.string.sound, R.string.system, R.string.advanced, R.string.wallpaper};
        title.setText(titles[index]);
        View column = root.findViewById(R.id.SettingsColumn);
        column.setPadding(column.getPaddingLeft(), column.getPaddingTop(), column.getPaddingRight(),
                (int)com.oblivion.os.core.UnitUtils.dpToPx(index == 5 ? 8 : 64));
        // Wallpaper has its own explicit Apply action, separate from system settings.
        View savePill = root.findViewById(R.id.BTConfirm);
        if (savePill != null) savePill.setVisibility(sectionIds[index] == R.id.SectionWallpaper ? View.GONE : View.VISIBLE);
        if (scroll != null) scroll.scrollTo(0, 0);
    }

    private boolean hasWallpaperChanges() {
        String uri = wallpaperUri != null ? wallpaperUri.toString() : "";
        return !uri.equals(preferences.getString(HomeWallpaperStore.KEY_URI, ""))
                || wallpaperType != preferences.getInt(HomeWallpaperStore.KEY_TYPE, HomeWallpaperStore.TYPE_DEFAULT)
                || wallpaperDim != HomeWallpaperStore.clampDim(preferences.getInt(HomeWallpaperStore.KEY_DIM, HomeWallpaperStore.DEFAULT_DIM));
    }

    private void updateWallpaperControls(View root) {
        if (wallpaperPreview == null || root == null) return;
        wallpaperPreview.setSource(wallpaperUri, wallpaperType);
        wallpaperPreview.setDimPercent(wallpaperDim);
        TextView status = root.findViewById(R.id.TVWallpaperState);
        status.setText(wallpaperBusy ? R.string.wallpaper_working : hasWallpaperChanges() ? R.string.wallpaper_ready :
                wallpaperType == HomeWallpaperStore.TYPE_VIDEO ? R.string.wallpaper_video_active :
                wallpaperType == HomeWallpaperStore.TYPE_IMAGE ? R.string.wallpaper_image_active : R.string.wallpaper_default_active);
        root.findViewById(R.id.BTWallpaperApply).setEnabled(!wallpaperBusy && hasWallpaperChanges());
        for (int button : new int[]{R.id.BTWallpaperImage, R.id.BTWallpaperVideo, R.id.BTWallpaperPreview, R.id.BTWallpaperReset, R.id.SBWallpaperDim}) {
            root.findViewById(button).setEnabled(!wallpaperBusy);
        }
    }

    private void stageWallpaper(Uri uri, int type) {
        final Context app = requireContext().getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        final int operation = ++wallpaperOperation;
        wallpaperBusy = true;
        updateWallpaperControls(getView());
        WallpaperMedia.IO.execute(() -> {
            boolean valid = false;
            try {
                WallpaperMedia.validate(app, uri, type).recycle(); // Validation bitmap was not published.
                valid = true;
            }
            catch (IOException | RuntimeException | OutOfMemoryError e) {
                DiagnosticLog.event(app, "WALLPAPER", "Wallpaper selection rejected during validation");
            }
            final boolean ok = valid;
            ui.post(() -> {
                if (operation != wallpaperOperation || getView() == null) return;
                wallpaperBusy = false;
                if (ok) {
                    wallpaperUri = uri;
                    wallpaperType = type;
                }
                else Toast.makeText(app, R.string.wallpaper_invalid_media, Toast.LENGTH_LONG).show();
                updateWallpaperControls(getView());
            });
        });
    }

    private void showWallpaperPreview() {
        previewDialog = new ContentDialog(requireContext(), R.layout.wallpaper_preview_dialog);
        previewDialog.setTitle(R.string.wallpaper_preview);
        previewDialog.enableBackButton();
        previewDialog.findViewById(R.id.LLBottomBar).setVisibility(View.GONE);
        WallpaperView preview = previewDialog.findViewById(R.id.DialogWallpaperPreview);
        preview.setSource(wallpaperUri, wallpaperType);
        preview.setDimPercent(wallpaperDim);
        preview.setPlaybackAllowed(true);
        previewDialog.show();
    }

    private void applyWallpaper() {
        final Context app = requireContext().getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        final Uri uri = wallpaperUri;
        final int type = wallpaperType;
        final int dim = wallpaperDim;
        final int operation = ++wallpaperOperation;
        wallpaperBusy = true;
        updateWallpaperControls(getView());
        WallpaperMedia.IO.execute(() -> {
            boolean success = false;
            try {
                WallpaperMedia.apply(app, uri, type, dim);
                success = true;
            }
            catch (IOException | RuntimeException e) {
                DiagnosticLog.event(app, "WALLPAPER", "Wallpaper apply rejected; a durable document grant or saved settings were unavailable");
            }
            final boolean applied = success;
            ui.post(() -> {
                if (operation != wallpaperOperation || getView() == null) return;
                wallpaperBusy = false;
                updateWallpaperControls(getView());
                Toast.makeText(app, applied ? R.string.wallpaper_applied : R.string.wallpaper_unavailable, Toast.LENGTH_SHORT).show();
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
