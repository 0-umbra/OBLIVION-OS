package com.oblivion.os;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.PreferenceManager;

import com.oblivion.os.box64.Box64Preset;
import com.oblivion.os.box64.Box64PresetManager;
import com.google.android.material.tabs.TabLayout;
import com.oblivion.os.container.Container;
import com.oblivion.os.container.ContainerManager;
import com.oblivion.os.container.Drive;
import com.oblivion.os.container.GraphicsDrivers;
import com.oblivion.os.contentdialog.AddEnvVarDialog;
import com.oblivion.os.contentdialog.AudioDriverConfigDialog;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.contentdialog.VortekConfigDialog;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.Callback;
import com.oblivion.os.container.DXWrapperPicker;
import com.oblivion.os.core.EnvVars;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.container.GraphicsDriverPicker;
import com.oblivion.os.core.KeyValueSet;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.core.StringUtils;
import com.oblivion.os.core.WineInfo;
import com.oblivion.os.core.WineInstaller;
import com.oblivion.os.core.WineRegistryEditor;
import com.oblivion.os.core.WineThemeManager;
import com.oblivion.os.core.WineUtils;
import com.oblivion.os.widget.CPUListView;
import com.oblivion.os.widget.ColorPickerView;
import com.oblivion.os.widget.EnvVarsView;
import com.oblivion.os.widget.FrameRating;
import com.oblivion.os.widget.ImagePickerView;
import com.oblivion.os.widget.SeekBar;
import com.oblivion.os.win32.MSLogFont;
import com.oblivion.os.win32.WinVersions;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ContainerDetailFragment extends Fragment {
    private ContainerManager manager;
    private int containerId;
    private Container container;
    private PreloaderDialog preloaderDialog;
    private Callback<String> openDirectoryCallback;
    private final androidx.activity.result.ActivityResultLauncher<String[]> guestWallpaperPicker = registerForActivityResult(
            new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(), uri -> {
                View view = getView();
                if (uri != null && view != null) ((ImagePickerView)view.findViewById(R.id.IPVDesktopBackgroundImage)).stage(uri);
            });

    public ContainerDetailFragment() {
        this(0);
    }

    public ContainerDetailFragment(int containerId) {
        Bundle args = new Bundle();
        args.putInt("container_id", containerId);
        setArguments(args);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(false);
        containerId = getArguments() == null ? 0 : getArguments().getInt("container_id");
        preloaderDialog = new PreloaderDialog(getActivity());
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == MainActivity.OPEN_DIRECTORY_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (data != null && data.getData() != null) {
                String path = FileUtils.getFilePathFromUri(data.getData());
                if (path != null && openDirectoryCallback != null) openDirectoryCallback.call(path);
            }
        }
        if (requestCode == MainActivity.OPEN_DIRECTORY_REQUEST_CODE) openDirectoryCallback = null;
    }

    @Override
    public void onDestroyView() {
        openDirectoryCallback = null;
        if (preloaderDialog != null) preloaderDialog.close();
        super.onDestroyView();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        AppCompatActivity activity = (AppCompatActivity)getActivity();
        ActionBar actionBar = activity != null ? activity.getSupportActionBar() : null;
        if (actionBar == null) return;
        actionBar.setTitle(isEditMode() ? R.string.edit_container : R.string.new_container);
        AppUtils.setThemedHomeAsUpIndicator(activity, actionBar, R.drawable.icon_action_bar_back);
    }

    @Override public void onResume() {
        super.onResume();
        View view = getView();
        if (view != null) ((ImagePickerView)view.findViewById(R.id.IPVDesktopBackgroundImage)).resumeDraft();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        View view = getView();
        if (view != null) {
            ImagePickerView picker = view.findViewById(R.id.IPVDesktopBackgroundImage);
            state.putBundle("guest_wallpaper_draft", picker.saveDraft());
            TabLayout tabs = view.findViewById(R.id.TabLayout);
            state.putInt("editor_tab", tabs.getSelectedTabPosition());
        }
    }

    public boolean isEditMode() {
        return container != null;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup root, @Nullable Bundle savedInstanceState) {
        final Context context = getContext();
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        final View view = inflater.inflate(R.layout.container_detail_fragment, root, false);
        View actions = view.findViewById(R.id.ContainerEditorActions);
        int leftPad = actions.getPaddingLeft(), rightPad = actions.getPaddingRight();
        int topPad = actions.getPaddingTop(), bottomPad = actions.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(actions, (v, insets) -> {
            // Keep buttons outside navigation/gesture edges even when bars are transient.
            // LauncherChrome already applies display-cutout padding to the whole editor.
            Insets nav = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars());
            Insets gesture = insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures());
            Insets cutout = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(leftPad + Math.max(0, Math.max(nav.left, gesture.left) - cutout.left), topPad,
                    rightPad + Math.max(0, Math.max(nav.right, gesture.right) - cutout.right),
                    bottomPad + Math.max(0, Math.max(nav.bottom, gesture.bottom) - cutout.bottom));
            return insets;
        });
        actions.post(() -> ViewCompat.requestApplyInsets(actions));
        View header = view.findViewById(R.id.ContainerEditorHeader);
        view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            // Compact split-screen windows still need room for the form and action dock.
            int visibility = bottom - top < 220 * view.getResources().getDisplayMetrics().density ? View.GONE : View.VISIBLE;
            if (header.getVisibility() != visibility) header.setVisibility(visibility);
        });
        manager = new ContainerManager(context);
        container = containerId > 0 ? manager.getContainerById(containerId) : null;

        ((TextView)view.findViewById(R.id.TVFormTitle)).setText(isEditMode()
            ? R.string.edit_container_welcome : R.string.new_container_welcome);
        ((TextView)view.findViewById(R.id.TVFormSubtitle)).setText(isEditMode()
            ? R.string.edit_container_description : R.string.new_container_description);
        ((TextView)view.findViewById(R.id.BTConfirm)).setText(isEditMode()
            ? R.string.save_changes : R.string.create_container);
        view.findViewById(R.id.BTCancel).setOnClickListener((v) -> closeEditor());

        final EditText etName = view.findViewById(R.id.ETName);

        if (isEditMode()) {
            etName.setText(container.getName());
        }
        else etName.setText(getString(R.string.container)+"-"+manager.getNextContainerId());

        final ArrayList<WineInfo> wineInfos = WineInstaller.getInstalledWineInfos(context);
        final Spinner sWineVersion = view.findViewById(R.id.SWineVersion);
        if (wineInfos.size() > 1) loadWineVersionSpinner(view, sWineVersion, wineInfos);

        loadScreenSizeSpinner(view, isEditMode() ? container.getScreenSize() : Container.DEFAULT_SCREEN_SIZE);

        final String oldGraphicsDriverConfig = isEditMode() ? container.getGraphicsDriverConfig() : "";
        String selectedGraphicsDriver = isEditMode() ? container.getGraphicsDriver() : GraphicsDrivers.getDefaultDriver(context);
        GraphicsDriverPicker graphicsDriverPicker = new GraphicsDriverPicker(view.findViewById(R.id.LLGraphicsDriver), selectedGraphicsDriver, oldGraphicsDriverConfig);

        String oldDXWrapperConfig = isEditMode() ? container.getDXWrapperConfig() : "";
        String selectedDXWrapper = isEditMode() ? container.getDXWrapper() : Container.DEFAULT_DXWRAPPER;
        DXWrapperPicker dxwrapperPicker = new DXWrapperPicker(view.findViewById(R.id.LLDXWrapper), graphicsDriverPicker, selectedDXWrapper, oldDXWrapperConfig);

        view.findViewById(R.id.BTHelpDXWrapper).setOnClickListener((v) -> AppUtils.showHelpBox(context, v, R.string.dxwrapper_help_content));

        Spinner sAudioDriver = view.findViewById(R.id.SAudioDriver);
        AppUtils.setSpinnerSelectionFromIdentifier(sAudioDriver, isEditMode() ? container.getAudioDriver() : Container.DEFAULT_AUDIO_DRIVER);

        final View vAudioDriverConfig = view.findViewById(R.id.BTAudioDriverConfig);
        vAudioDriverConfig.setTag(isEditMode() ? container.getAudioDriverConfig() : "");
        vAudioDriverConfig.setOnClickListener((v) -> (new AudioDriverConfigDialog(v)).show());

        final Spinner sHUDMode = view.findViewById(R.id.SHUDMode);
        sHUDMode.setSelection(isEditMode() ? container.getHUDMode() : FrameRating.Mode.DISABLED.ordinal());

        final Spinner sStartupSelection = view.findViewById(R.id.SStartupSelection);
        byte oldStartupSelection = isEditMode() ? container.getStartupSelection() : -1;
        sStartupSelection.setSelection(oldStartupSelection != -1 ? oldStartupSelection : Container.STARTUP_SELECTION_ESSENTIAL);

        final Spinner sWinVersion = view.findViewById(R.id.SWinVersion);
        sWinVersion.setTag((byte)-1);

        final Spinner sBox64Preset = view.findViewById(R.id.SBox64Preset);
        Box64PresetManager.loadSpinner(sBox64Preset, isEditMode() ? container.getBox64Preset() : preferences.getString("box64_preset", Box64Preset.DEFAULT));

        final CPUListView cpuListView = view.findViewById(R.id.CPUListView);
        final CPUListView cpuListViewWoW64 = view.findViewById(R.id.CPUListViewWoW64);

        cpuListView.setCheckedCPUList(isEditMode() ? container.getCPUList(true) : Container.getFallbackCPUList());
        cpuListViewWoW64.setCheckedCPUList(isEditMode() ? container.getCPUListWoW64(true) : Container.getFallbackCPUList());

        createWineConfigurationTab(view);
        if (savedInstanceState != null) {
            ((ImagePickerView)view.findViewById(R.id.IPVDesktopBackgroundImage)).restoreDraft(savedInstanceState.getBundle("guest_wallpaper_draft"));
        }
        final EnvVarsView envVarsView = createEnvVarsTab(view);
        createWinComponentsTab(view, isEditMode() ? container.getWinComponents() : Container.DEFAULT_WINCOMPONENTS);
        createDrivesTab(view);

        TabLayout tabs = view.findViewById(R.id.TabLayout);
        ScrollView scroll = view.findViewById(R.id.ContainerEditorScroll);
        AppUtils.setupTabLayout(view, R.id.TabLayout, (tabResId) -> {
            scroll.scrollTo(0, 0);
            if (tabResId == R.id.LLTabAdvanced) if ((byte)sWinVersion.getTag() == -1) WinVersions.loadSpinner(container, sWinVersion);
        }, R.id.LLTabEssentials, R.id.LLTabWineConfiguration, R.id.LLTabWinComponents, R.id.LLTabEnvVars, R.id.LLTabDrives, R.id.LLTabAdvanced);

        if (savedInstanceState != null) {
            TabLayout.Tab tab = tabs.getTabAt(savedInstanceState.getInt("editor_tab"));
            if (tab != null) tab.select();
        }
        final View confirmButton = view.findViewById(R.id.BTConfirm);
        confirmButton.setOnClickListener((v) -> {
            String name = etName.getText().toString().trim();
            if (name.isEmpty()) {
                tabs.getTabAt(0).select();
                etName.setError(getString(R.string.container_name_required));
                etName.requestFocus();
                return;
            }
            if (!isScreenSizeValid(view)) {
                tabs.getTabAt(0).select();
                EditText width = view.findViewById(R.id.ETScreenWidth);
                EditText height = view.findViewById(R.id.ETScreenHeight);
                width.setError(getString(R.string.screen_size_invalid));
                height.setError(getString(R.string.screen_size_invalid));
                width.requestFocus();
                return;
            }

            ImagePickerView imagePicker = view.findViewById(R.id.IPVDesktopBackgroundImage);
            if (imagePicker.isLoading()) {
                AppUtils.showToast(context, R.string.wallpaper_working);
                return;
            }
            if (containerId > 0 && (container == null || !container.getRootDir().isDirectory())) {
                AppUtils.showToast(context, R.string.container_not_found);
                return;
            }
            try {
                String screenSize = getScreenSize(view);
                String envVars = envVarsView.getEnvVars();
                String graphicsDriver = graphicsDriverPicker.getGraphicsDriver();
                String dxwrapper = dxwrapperPicker.getDXWrapper();
                String dxwrapperConfig = dxwrapperPicker.getDXWrapperConfig();
                String graphicsDriverConfig = graphicsDriverPicker.getGraphicsDriverConfig();
                String audioDriverConfig = vAudioDriverConfig.getTag().toString();
                String audioDriver = StringUtils.parseIdentifier(sAudioDriver.getSelectedItem());
                String wincomponents = getWinComponents(view);
                String drives = getDrives(view);
                byte hudMode = (byte)sHUDMode.getSelectedItemPosition();
                String cpuList = cpuListView.getCheckedCPUListAsString();
                String cpuListWoW64 = cpuListViewWoW64.getCheckedCPUListAsString();
                byte startupSelection = (byte)sStartupSelection.getSelectedItemPosition();
                String box64Preset = Box64PresetManager.getSpinnerSelectedId(sBox64Preset);
                String desktopTheme = getDesktopTheme(view);

                File staged = imagePicker.getStagedFile();
                boolean useStaged = staged != null && new WineThemeManager.ThemeInfo(desktopTheme).wallpaperId.equals("user-wallpaper");
                if (isEditMode()) {
                    if (useStaged && !WineThemeManager.installUserWallpaper(staged, container)) {
                        AppUtils.showToast(context, R.string.guest_wallpaper_failed);
                        return;
                    }
                    container.setName(name);
                    container.setScreenSize(screenSize);
                    container.setEnvVars(envVars);
                    container.setCPUList(cpuList);
                    container.setCPUListWoW64(cpuListWoW64);
                    container.setGraphicsDriver(graphicsDriver);
                    container.setDXWrapper(dxwrapper);
                    container.setDXWrapperConfig(dxwrapperConfig);
                    container.setGraphicsDriverConfig(graphicsDriverConfig);
                    container.setAudioDriver(audioDriver);
                    container.setAudioDriverConfig(audioDriverConfig);
                    container.setWinComponents(wincomponents);
                    container.setDrives(drives);
                    container.setHUDMode(hudMode);
                    container.setStartupSelection(startupSelection);
                    container.setBox64Preset(box64Preset);
                    container.setDesktopTheme(desktopTheme);
                    container.saveData();

                    saveWineRegistryKeys(view);

                    boolean requireRestart = graphicsDriver.equals(GraphicsDrivers.VORTEK) && VortekConfigDialog.isRequireRestart(oldGraphicsDriverConfig, graphicsDriverConfig);
                    if (requireRestart) ContentDialog.confirm(context, R.string.the_settings_have_been_changed_do_you_want_to_restart_the_app, () -> AppUtils.restartApplication(context));

                    closeEditor();
                }
                else {
                    JSONObject data = new JSONObject();
                    data.put("name", name);
                    data.put("screenSize", screenSize);
                    data.put("envVars", envVars);
                    data.put("cpuList", cpuList);
                    data.put("cpuListWoW64", cpuListWoW64);
                    data.put("graphicsDriver", graphicsDriver);
                    data.put("dxwrapper", dxwrapper);
                    data.put("dxwrapperConfig", dxwrapperConfig);
                    data.put("graphicsDriverConfig", graphicsDriverConfig);
                    data.put("audioDriver", audioDriver);
                    data.put("audioDriverConfig", audioDriverConfig);
                    data.put("wincomponents", wincomponents);
                    data.put("drives", drives);
                    data.put("hudMode", hudMode);
                    data.put("startupSelection", startupSelection);
                    data.put("box64Preset", box64Preset);
                    data.put("desktopTheme", desktopTheme);

                    if (wineInfos.size() > 1) {
                        data.put("wineVersion", wineInfos.get(sWineVersion.getSelectedItemPosition()).identifier());
                    }

                    confirmButton.setEnabled(false);
                    preloaderDialog.show(R.string.creating_container);
                    final File createWallpaper = useStaged ? imagePicker.takeStagedFile() : null;
                    manager.createContainerAsync(data, createWallpaper, (container) -> {
                        if (getView() != view || !isAdded()) {
                            if (createWallpaper != null) createWallpaper.delete();
                            return;
                        }
                        if (container == null) imagePicker.restoreStagedFile(createWallpaper);
                        if (container != null) {
                            this.container = container;
                            saveWineRegistryKeys(view);
                        }
                        preloaderDialog.close();
                        confirmButton.setEnabled(true);
                        if (container != null) closeEditor();
                        else AppUtils.showToast(context, R.string.container_creation_failed);
                    });
                }
            }
            catch (JSONException e) {}
        });
        return view;
    }

    private boolean isScreenSizeValid(View view) {
        Spinner screenSize = view.findViewById(R.id.SScreenSize);
        if (screenSize.getSelectedItemPosition() != 0) return true;

        String widthValue = ((EditText)view.findViewById(R.id.ETScreenWidth)).getText().toString().trim();
        String heightValue = ((EditText)view.findViewById(R.id.ETScreenHeight)).getText().toString().trim();
        if (!widthValue.matches("[0-9]+") || !heightValue.matches("[0-9]+")) return false;

        try {
            int width = Integer.parseInt(widthValue);
            int height = Integer.parseInt(heightValue);
            return width > 0 && height > 0 && (width % 2) == 0 && (height % 2) == 0;
        }
        catch (NumberFormatException e) {
            return false;
        }
    }

    private void closeEditor() {
        if (getActivity() instanceof MainActivity) ((MainActivity)getActivity()).onBackPressed();
    }

    private void saveWineRegistryKeys(View view) {
        File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            Spinner sSystemFont = view.findViewById(R.id.SSystemFont);
            WineUtils.setSystemFont(registryEditor, sSystemFont.getSelectedItem().toString());

            SeekBar sbLogPixels = view.findViewById(R.id.SBLogPixels);
            registryEditor.setDwordValue("Control Panel\\Desktop", "LogPixels", (int)sbLogPixels.getValue());

            Spinner sMouseWarpOverride = view.findViewById(R.id.SMouseWarpOverride);

            final String[] mouseWarpOverrideValues = new String[]{"disable", "enable", "force"};
            registryEditor.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", mouseWarpOverrideValues[sMouseWarpOverride.getSelectedItemPosition()]);

            registryEditor.setStringValue("Software\\Wine\\Direct3D", "shader_backend", "glsl");
            registryEditor.setStringValue("Software\\Wine\\Direct3D", "UseGLSL", "enabled");
        }

        Spinner sWinVersion = view.findViewById(R.id.SWinVersion);
        int oldPosition = (byte)sWinVersion.getTag();
        if (oldPosition != -1) {
            int newPosition = sWinVersion.getSelectedItemPosition();
            if (oldPosition != newPosition) WineUtils.setWinVersion(container, newPosition);
        }
    }

    private void createWineConfigurationTab(View view) {
        Context context = getContext();

        WineThemeManager.ThemeInfo desktopTheme = new WineThemeManager.ThemeInfo(isEditMode() ? container.getDesktopTheme() : WineThemeManager.DEFAULT_DESKTOP_THEME);
        RadioGroup rgDesktopTheme = view.findViewById(R.id.RGDesktopTheme);
        rgDesktopTheme.check(desktopTheme.theme == WineThemeManager.Theme.LIGHT ? R.id.RBLight : R.id.RBDark);
        final ImagePickerView ipvDesktopBackgroundImage = view.findViewById(R.id.IPVDesktopBackgroundImage);
        ipvDesktopBackgroundImage.configure(desktopTheme.wallpaperId,
                container == null ? null : WineThemeManager.getUserWallpaperFile(container), () -> {
                    try { guestWallpaperPicker.launch(new String[]{"image/*"}); }
                    catch (android.content.ActivityNotFoundException e) { AppUtils.showToast(context, R.string.open_android_file_explorer); }
                });
        final ColorPickerView cpvDesktopBackgroundColor = view.findViewById(R.id.CPVDesktopBackgroundColor);
        cpvDesktopBackgroundColor.setColor(desktopTheme.backgroundColor);

        Spinner sDesktopBackgroundType = view.findViewById(R.id.SDesktopBackgroundType);
        sDesktopBackgroundType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                WineThemeManager.BackgroundType type = WineThemeManager.BackgroundType.values()[position];
                ipvDesktopBackgroundImage.setVisibility(View.GONE);
                cpvDesktopBackgroundColor.setVisibility(View.GONE);

                if (type == WineThemeManager.BackgroundType.IMAGE) {
                    ipvDesktopBackgroundImage.setVisibility(View.VISIBLE);
                }
                else if (type == WineThemeManager.BackgroundType.COLOR) {
                    cpvDesktopBackgroundColor.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        sDesktopBackgroundType.setSelection(desktopTheme.backgroundType.ordinal());

        File containerDir = isEditMode() ? container.getRootDir() : null;
        File userRegFile = new File(containerDir, ".wine/user.reg");

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            Spinner sSystemFont = view.findViewById(R.id.SSystemFont);
            MSLogFont msLogFont = (new MSLogFont()).fromByteArray(registryEditor.getHexValues("Control Panel\\Desktop\\WindowMetrics", "CaptionFont"));
            AppUtils.setSpinnerSelectionFromValue(sSystemFont, msLogFont.getFaceName());

            SeekBar sbLogPixels = view.findViewById(R.id.SBLogPixels);
            sbLogPixels.setValue(registryEditor.getDwordValue("Control Panel\\Desktop", "LogPixels", 96));

            List<String> mouseWarpOverrideList = Arrays.asList(context.getString(R.string.disable), context.getString(R.string.enable), context.getString(R.string.force));
            Spinner sMouseWarpOverride = view.findViewById(R.id.SMouseWarpOverride);
            sMouseWarpOverride.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, mouseWarpOverrideList));
            AppUtils.setSpinnerSelectionFromValue(sMouseWarpOverride, registryEditor.getStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", "disable"));
        }
    }

    public static String getScreenSize(View view) {
        Spinner sScreenSize = view.findViewById(R.id.SScreenSize);
        String value = sScreenSize.getSelectedItem().toString();
        if (sScreenSize.getSelectedItemPosition() == 0) {
            value = Container.DEFAULT_SCREEN_SIZE;
            String strWidth = ((EditText)view.findViewById(R.id.ETScreenWidth)).getText().toString().trim();
            String strHeight = ((EditText)view.findViewById(R.id.ETScreenHeight)).getText().toString().trim();
            if (strWidth.matches("[0-9]+") && strHeight.matches("[0-9]+")) {
                int width = Integer.parseInt(strWidth);
                int height = Integer.parseInt(strHeight);
                if ((width % 2) == 0 && (height % 2) == 0) return width+"x"+height;
            }
        }
        return StringUtils.parseIdentifier(value);
    }

    private String getDesktopTheme(View view) {
        Spinner sDesktopBackgroundType = view.findViewById(R.id.SDesktopBackgroundType);
        WineThemeManager.BackgroundType type = WineThemeManager.BackgroundType.values()[sDesktopBackgroundType.getSelectedItemPosition()];
        RadioGroup rgDesktopTheme = view.findViewById(R.id.RGDesktopTheme);
        ImagePickerView ipvDesktopBackgroundImage = view.findViewById(R.id.IPVDesktopBackgroundImage);
        ColorPickerView cpvDesktopBackground = view.findViewById(R.id.CPVDesktopBackgroundColor);
        WineThemeManager.Theme theme = rgDesktopTheme.getCheckedRadioButtonId() == R.id.RBLight ? WineThemeManager.Theme.LIGHT : WineThemeManager.Theme.DARK;

       String desktopTheme = theme+","+type+","+cpvDesktopBackground.getColorAsString();
        if (type == WineThemeManager.BackgroundType.IMAGE) {
            String selectedSource = ipvDesktopBackgroundImage.getSelectedSource();
            String wallpaperId = !selectedSource.equals(WineThemeManager.DEFAULT_WALLPAPER_ID) && selectedSource.startsWith("wallpaper-") ? selectedSource : "0";
            File image = ipvDesktopBackgroundImage.getStagedFile();
            if (image == null && container != null) image = WineThemeManager.getUserWallpaperFile(container);
            if (selectedSource.equals("user-wallpaper")) {
                // Keep legacy custom tokens on unrelated edits, even if their file is currently missing.
                if (image != null && image.isFile()) wallpaperId = Long.toString(image.lastModified());
                else if (container != null && new WineThemeManager.ThemeInfo(container.getDesktopTheme()).wallpaperId.equals("user-wallpaper")) {
                    String old = container.getDesktopTheme();
                    wallpaperId = old.substring(old.lastIndexOf(',') + 1);
                }
            }
            desktopTheme += "," + wallpaperId;
        }
        return desktopTheme;
    }

    public static void loadScreenSizeSpinner(View view, String selectedValue) {
        final Spinner sScreenSize = view.findViewById(R.id.SScreenSize);

        final LinearLayout llCustomScreenSize = view.findViewById(R.id.LLCustomScreenSize);
        sScreenSize.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                llCustomScreenSize.setVisibility(sScreenSize.getSelectedItemPosition() == 0 ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        boolean found = AppUtils.setSpinnerSelectionFromIdentifier(sScreenSize, selectedValue);
        if (!found) {
            sScreenSize.setSelection(0);
            String[] screenSize = selectedValue.split("x");
            ((EditText)view.findViewById(R.id.ETScreenWidth)).setText(screenSize[0]);
            ((EditText)view.findViewById(R.id.ETScreenHeight)).setText(screenSize[1]);
        }
    }

    public static String getWinComponents(View view) {
        ViewGroup parent = view.findViewById(R.id.LLTabWinComponents);
        ArrayList<View> views = new ArrayList<>();
        AppUtils.findViewsWithClass(parent, Spinner.class, views);
        String[] wincomponents = new String[views.size()];

        for (int i = 0; i < views.size(); i++) {
            Spinner spinner = (Spinner)views.get(i);
            wincomponents[i] = spinner.getTag()+"="+spinner.getSelectedItemPosition();
        }
        return String.join(",", wincomponents);
    }

    public static void createWinComponentsTab(View view, String wincomponents) {
        Context context = view.getContext();
        LayoutInflater inflater = LayoutInflater.from(context);
        ViewGroup tabView = view.findViewById(R.id.LLTabWinComponents);
        ViewGroup directxSectionView = tabView.findViewById(R.id.LLWinComponentsDirectX);
        ViewGroup generalSectionView = tabView.findViewById(R.id.LLWinComponentsGeneral);

        for (String[] wincomponent : new KeyValueSet(wincomponents)) {
            final String name = wincomponent[0];
            ViewGroup parent = name.startsWith("direct") || name.startsWith("x") ? directxSectionView : generalSectionView;
            View itemView = inflater.inflate(R.layout.wincomponent_list_item, parent, false);
            ((TextView)itemView.findViewById(R.id.TextView)).setText(StringUtils.getString(context, name));
            Spinner spinner = itemView.findViewById(R.id.Spinner);
            spinner.setSelection(Integer.parseInt(wincomponent[1]), false);
            spinner.setTag(name);
            parent.addView(itemView);
        }
    }

    private EnvVarsView createEnvVarsTab(final View view) {
        final Context context = view.getContext();
        final EnvVarsView envVarsView = view.findViewById(R.id.EnvVarsView);
        envVarsView.setEnvVars(new EnvVars(isEditMode() ? container.getEnvVars() : Container.DEFAULT_ENV_VARS));
        view.findViewById(R.id.BTAddEnvVar).setOnClickListener((v) -> (new AddEnvVarDialog(context, envVarsView)).show());
        return envVarsView;
    }

    private String getDrives(View view) {
        LinearLayout parent = view.findViewById(R.id.LLDrives);
        String drives = "";

        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            Spinner spinner = child.findViewById(R.id.Spinner);
            EditText editText = child.findViewById(R.id.EditText);
            String path = editText.getText().toString().replace(":", "").trim();
            if (!path.isEmpty()) drives += spinner.getSelectedItem()+path;
        }
        return drives;
    }

    private void createDrivesTab(View view) {
        final Context context = getContext();

        final LinearLayout parent = view.findViewById(R.id.LLDrives);
        final View emptyTextView = view.findViewById(R.id.TVDrivesEmptyText);
        LayoutInflater inflater = LayoutInflater.from(context);
        final String drives = isEditMode() ? container.getDrives() : Container.DEFAULT_DRIVES;
        final String[] driveLetters = new String[Container.MAX_DRIVE_LETTERS];
        for (int i = 0; i < driveLetters.length; i++) driveLetters[i] = ((char)(i + 68))+":";

        Callback<Drive> addItem = (drive) -> {
            final View itemView = inflater.inflate(R.layout.drive_list_item, parent, false);
            Spinner spinner = itemView.findViewById(R.id.Spinner);
            spinner.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, driveLetters));
            AppUtils.setSpinnerSelectionFromValue(spinner, drive.letter+":");

            final EditText editText = itemView.findViewById(R.id.EditText);
            editText.setText(drive.path);

            itemView.findViewById(R.id.BTSearch).setOnClickListener((v) -> showDriveSearchPopupMenu(v, drive, editText));
            itemView.findViewById(R.id.BTRemove).setOnClickListener((v) -> {
                parent.removeView(itemView);
                if (parent.getChildCount() == 0) emptyTextView.setVisibility(View.VISIBLE);
            });
            parent.addView(itemView);
        };
        for (Drive drive : Container.drivesIterator(drives)) addItem.call(drive);

        view.findViewById(R.id.BTAddDrive).setOnClickListener((v) -> {
            if (parent.getChildCount() >= Container.MAX_DRIVE_LETTERS) return;
            final String nextDriveLetter = String.valueOf(driveLetters[parent.getChildCount()].charAt(0));
            addItem.call(new Drive(nextDriveLetter, ""));
        });

        if (drives.isEmpty()) emptyTextView.setVisibility(View.VISIBLE);
    }

    private void showDriveSearchPopupMenu(View anchorView, final Drive drive, final EditText editText) {
        final FragmentActivity activity = getActivity();
        if (activity == null) return;
        final Fragment $this = ContainerDetailFragment.this;

        PopupMenu popupMenu = new PopupMenu(activity, anchorView);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) popupMenu.setForceShowIcon(true);
        popupMenu.inflate(R.menu.drive_search_popup_menu);
        Menu menu = popupMenu.getMenu();
        SubMenu subMenu = menu.findItem(R.id.menu_item_locations).getSubMenu();
        ArrayList<Container> containers = manager.getContainers();
        for (int i = 0; i < containers.size(); i++) {
            Container container = containers.get(i);
            subMenu.add(0, 0, container.id, container.getName()+" (Drive C:)");
        }

        popupMenu.setOnMenuItemClickListener((menuItem) -> {
            int itemId = menuItem.getItemId();
            switch (itemId) {
                case R.id.menu_item_open_directory:
                    openDirectoryCallback = (path) -> {
                        drive.path = path;
                        editText.setText(path);
                    };

                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.fromFile(Environment.getExternalStorageDirectory()));
                    activity.startActivityFromFragment($this, intent, MainActivity.OPEN_DIRECTORY_REQUEST_CODE);
                    break;
                case R.id.menu_item_downloads:
                    drive.path = AppUtils.DIRECTORY_DOWNLOADS;
                    editText.setText(AppUtils.DIRECTORY_DOWNLOADS);
                    break;
                case R.id.menu_item_internal_storage:
                    drive.path = AppUtils.INTERNAL_STORAGE;
                    editText.setText(AppUtils.INTERNAL_STORAGE);
                    break;
                default:
                    Container container = manager.getContainerById(menuItem.getOrder());
                    if (container != null) {
                        String path = container.getRootDir()+"/.wine/drive_c";
                        drive.path = path;
                        editText.setText(path);
                    }
                    break;
            }
            return true;
        });

        popupMenu.show();
    }

    private void loadWineVersionSpinner(final View view, Spinner sWineVersion, final ArrayList<WineInfo> wineInfos) {
        final Context context = getContext();
        sWineVersion.setEnabled(!isEditMode());
        view.findViewById(R.id.LLWineVersion).setVisibility(View.VISIBLE);
        sWineVersion.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, wineInfos));
        if (isEditMode()) AppUtils.setSpinnerSelectionFromValue(sWineVersion, WineInfo.fromIdentifier(context, container.getWineVersion()).toString());
    }
}
