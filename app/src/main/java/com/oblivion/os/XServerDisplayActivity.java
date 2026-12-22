package com.oblivion.os;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.oblivion.os.alsaserver.ALSAClient;
import com.oblivion.os.container.AudioDrivers;
import com.oblivion.os.container.Container;
import com.oblivion.os.container.ContainerManager;
import com.oblivion.os.container.DXWrappers;
import com.oblivion.os.container.GraphicsDrivers;
import com.oblivion.os.container.Shortcut;
import com.oblivion.os.contentdialog.ActiveWindowsDialog;
import com.oblivion.os.contentdialog.AudioDriverConfigDialog;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.contentdialog.DXVKConfigDialog;
import com.oblivion.os.contentdialog.DebugDialog;
import com.oblivion.os.contentdialog.DiagnosticsDialog;
import com.oblivion.os.contentdialog.ScreenEffectDialog;
import com.oblivion.os.contentdialog.TurnipConfigDialog;
import com.oblivion.os.contentdialog.VKD3DConfigDialog;
import com.oblivion.os.contentdialog.VirGLConfigDialog;
import com.oblivion.os.contentdialog.WineD3DConfigDialog;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.ContainerSessionState;
import com.oblivion.os.core.GuestRuntimeLease;
import com.oblivion.os.core.DefaultVersion;
import com.oblivion.os.core.EnvVars;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.GuestLaunchFormat;
import com.oblivion.os.core.GeneralComponents;
import com.oblivion.os.core.KeyValueSet;
import com.oblivion.os.core.LocaleHelper;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.core.ProcessHelper;
import com.oblivion.os.core.StringUtils;
import com.oblivion.os.core.TarCompressorUtils;
import com.oblivion.os.core.Win32AppWorkarounds;
import com.oblivion.os.core.WineInfo;
import com.oblivion.os.core.WineInstaller;
import com.oblivion.os.core.WineRegistryEditor;
import com.oblivion.os.core.WineStartMenuCreator;
import com.oblivion.os.core.WineFileExplorer;
import com.oblivion.os.core.WineThemeManager;
import com.oblivion.os.core.WineUtils;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.inputcontrols.ControlsProfile;
import com.oblivion.os.inputcontrols.ExternalController;
import com.oblivion.os.inputcontrols.InputControlsManager;
import com.oblivion.os.math.Mathf;
import com.oblivion.os.renderer.GLRenderer;
import com.oblivion.os.services.ForegroundService;
import com.oblivion.os.widget.FrameRating;
import com.oblivion.os.widget.SessionControlDeck;
import com.oblivion.os.widget.InputControlsView;
import com.oblivion.os.widget.MagnifierView;
import com.oblivion.os.widget.TouchpadView;
import com.oblivion.os.widget.SessionEdgeDrawers;
import com.oblivion.os.widget.XServerView;
import com.oblivion.os.winhandler.TaskManagerDialog;
import com.oblivion.os.winhandler.WinHandler;
import com.oblivion.os.xconnector.UnixSocketConfig;
import com.oblivion.os.xenvironment.BundledWineBus;
import com.oblivion.os.xenvironment.RootFS;
import com.oblivion.os.xenvironment.XEnvironment;
import com.oblivion.os.xenvironment.components.ALSAServerComponent;
import com.oblivion.os.xenvironment.components.GuestProgramLauncherComponent;
import com.oblivion.os.xenvironment.components.NetworkInfoUpdateComponent;
import com.oblivion.os.xenvironment.components.PulseAudioComponent;
import com.oblivion.os.xenvironment.components.SysVSharedMemoryComponent;
import com.oblivion.os.xenvironment.components.VirGLRendererComponent;
import com.oblivion.os.xenvironment.components.VortekRendererComponent;
import com.oblivion.os.xenvironment.components.XServerComponent;
import com.oblivion.os.xserver.Atom;
import com.oblivion.os.xserver.Property;
import com.oblivion.os.xserver.ScreenInfo;
import com.oblivion.os.xserver.Window;
import com.oblivion.os.xserver.WindowManager;
import com.oblivion.os.xserver.XServer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class XServerDisplayActivity extends AppCompatActivity {
    private XServerView xServerView;
    private InputControlsView inputControlsView;
    private TouchpadView touchpadView;
    private XEnvironment environment;
    private SessionEdgeDrawers edgeDrawers;
    private Container container;
    private XServer xServer;
    private InputControlsManager inputControlsManager;
    private RootFS rootFS;
    private FrameRating frameRating;
    private Runnable editInputControlsCallback;
    private Shortcut shortcut;
    private String[] graphicsDriver = {GraphicsDrivers.DEFAULT_VULKAN_DRIVER, GraphicsDrivers.DEFAULT_OPENGL_DRIVER};
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    private String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private ScreenInfo screenInfo = new ScreenInfo(Container.DEFAULT_SCREEN_SIZE);
    private KeyValueSet[] dxwrapperConfig;
    private KeyValueSet[] graphicsDriverConfig = {new KeyValueSet(), new KeyValueSet()};
    private KeyValueSet audioDriverConfig = new KeyValueSet();
    private String wincomponents;
    private WineInfo wineInfo;
    private final EnvVars envVars = new EnvVars();
    private EnvVars overrideEnvVars;
    private ClipboardManager clipboardManager;
    private SharedPreferences preferences;
    private final WinHandler winHandler = new WinHandler(this);
    private static final int STUDIO_REQUEST = 31;
    private static final String MENU_GESTURE = "guest_four_finger_menu";
    private static final String LONG_PRESS_DRAG = "guest_long_press_drag";
    private Runnable reloadStudio;
    private float globalCursorSpeed = 1.0f;
    private MagnifierView magnifierView;
    private DebugDialog debugDialog;
    public volatile int frameRatingWindowId = -1;
    private Win32AppWorkarounds win32AppWorkarounds;
    private String screenEffectProfile;

    public static final String OPEN_GUEST_DOCUMENT = "open_guest_document";
    private volatile String guestFileManager = WineFileExplorer.LEGACY_NAME;
    private final java.util.concurrent.atomic.AtomicInteger explorerMaps = new java.util.concurrent.atomic.AtomicInteger();

    private static final String LOG_TAG = "OBLIVION-Startup";
    /** Time without a mapped window after which the preloader is failed instead of spinning forever. */
    private static final long STARTUP_WATCHDOG_TIMEOUT_MS = 120_000L;
    // The runtime shares fixed X sockets, a WinHandler port and the xuser link. Keep them
    // reserved until the previous worker has finished teardown, even after onDestroy.
    private static XServerDisplayActivity sessionOwner; // UI thread only
    private final ContainerSessionState session = new ContainerSessionState();
    private final Handler sessionUi = new Handler(Looper.getMainLooper());
    private final ExecutorService sessionWorker = Executors.newSingleThreadExecutor(r -> new Thread(r, "container-session"));
    private final Runnable startupWatchdog = () -> {
        if (session.isStarting()) failStartup(getString(R.string.container_startup_timeout), null);
    };
    private PreloaderDialog preloaderDialog;
    private GuestRuntimeLease runtimeLease;
    private boolean surfacePaused;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        AppUtils.setActivityTheme(this);
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null && sessionOwner == null) runtimeLease = GuestRuntimeLease.tryAcquire();
        if (runtimeLease == null) {
            AppUtils.showToast(this, savedInstanceState == null ? R.string.container_session_busy : R.string.container_session_not_restored);
            sessionWorker.shutdown();
            finish();
            return;
        }
        sessionOwner = this;
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);
        setContentView(R.layout.xserver_display_activity);
        ForegroundService.startSession(this);

        preloaderDialog = new PreloaderDialog(this);
        preloaderDialog.setOnBack(this::confirmExit);
        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        DiagnosticLog.event(this, "STARTUP", "Container startup requested; mode="
                + (isGenerateWineprefix() ? "wineprefix generation" : "container launch"));
        boolean useAndroidClipboardOnWine = preferences.getBoolean("use_android_clipboard_on_wine", false);
        clipboardManager = useAndroidClipboardOnWine ? (ClipboardManager)getSystemService(CLIPBOARD_SERVICE) : null;

        edgeDrawers = findViewById(R.id.SessionDrawers);
        boolean enableLogs = preferences.getBoolean("enable_wine_debug", false) || preferences.getInt("box64_logs", 0) >= 1;
        if (enableLogs) ProcessHelper.addDebugCallback(debugDialog = new DebugDialog(this));

        rootFS = RootFS.find(this);
        if (isGenerateWineprefix()) wineInfo = getIntent().getParcelableExtra("wine_info");

        if (!isGenerateWineprefix()) {
            ContainerManager containerManager = new ContainerManager(this);
            container = containerManager.getContainerById(getIntent().getIntExtra("container_id", 0));
            if (container == null || !container.getRootDir().isDirectory()) {
                failStartup(getString(R.string.container_not_found), null);
                return;
            }
            if (!containerManager.activateContainer(container)) {
                failStartup("Could not select the container home", null);
                return;
            }
            String wineVersion = container.getWineVersion();
            wineInfo = WineInfo.fromIdentifier(this, wineVersion);
            if (wineInfo != WineInfo.MAIN_WINE_INFO) rootFS.setWinePath(wineInfo.path);

            if (container.getExtra("wineprefixNeedsUpdate").equals("t")) {
                preloaderDialog.show(R.string.updating_system_files);
                startStartupWatchdog();
                sessionWorker.execute(() -> {
                    if (session.isClosing()) return;
                    try {
                        environment = WineUtils.createWineprefixUpdate(this, rootFS, status -> sessionUi.post(() -> {
                            if (session.isClosing()) return;
                            if (status == 0) {
                                closeSession("prefix update complete", true, () -> {
                                    if (!WineUtils.markWineprefixUpdated(new File(container.getRootDir(), ".wine"))) {
                                        throw new IllegalStateException("Could not save the Wine prefix update marker");
                                    }
                                    container.putExtra("wineprefixNeedsUpdate", null);
                                    container.putExtra("wincomponents", null);
                                    container.saveData();
                                }, AppUtils::restartActivity);
                            }
                            else failStartup("Wine prefix update exit code " + status, null);
                        }));
                        environment.startEnvironmentComponents(session::isClosing);
                    }
                    catch (RuntimeException | LinkageError e) {
                        sessionUi.post(() -> failStartup("Wine prefix update", e));
                    }
                });
                return;
            }

            win32AppWorkarounds = new Win32AppWorkarounds(this);

            String shortcutPath = getIntent().getStringExtra("shortcut_path");
            if (shortcutPath != null && !shortcutPath.isEmpty()) shortcut = new Shortcut(container, new File(shortcutPath));

            String graphicsDriver = container.getGraphicsDriver();
            audioDriver = container.getAudioDriver();
            String dxwrapper = container.getDXWrapper();
            wincomponents = container.getWinComponents();
            String dxwrapperConfig = container.getDXWrapperConfig();
            String graphicsDriverConfig = container.getGraphicsDriverConfig();
            audioDriverConfig = new KeyValueSet(container.getAudioDriverConfig());
            screenInfo = resolveScreenInfo(container.getScreenSize());

            if (shortcut != null) {
                graphicsDriver = shortcut.getExtra("graphicsDriver", container.getGraphicsDriver());
                audioDriver = shortcut.getExtra("audioDriver", container.getAudioDriver());
                dxwrapper = shortcut.getExtra("dxwrapper", container.getDXWrapper());
                wincomponents = shortcut.getExtra("wincomponents", container.getWinComponents());
                dxwrapperConfig = shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig());
                graphicsDriverConfig = shortcut.getExtra("graphicsDriverConfig", container.getGraphicsDriverConfig());
                audioDriverConfig = new KeyValueSet(shortcut.getExtra("audioDriverConfig", container.getAudioDriverConfig()));
                screenInfo = resolveScreenInfo(shortcut.getExtra("screenSize", container.getScreenSize()));

                String dinputMapperType = shortcut.getExtra("dinputMapperType");
                if (!dinputMapperType.isEmpty()) winHandler.gamepadHandler.setDInputMapperType(Byte.parseByte(dinputMapperType));

                win32AppWorkarounds.applyStartupWorkarounds(!shortcut.wmClass.isEmpty() ? shortcut.wmClass : shortcut.path);
            }
            else {
                Intent intent = getIntent();
                if (intent.hasExtra("exec_path")) win32AppWorkarounds.applyStartupWorkarounds(FileUtils.getName(intent.getStringExtra("exec_path")));
            }

            this.graphicsDriver = GraphicsDrivers.parseIdentifiers(graphicsDriver);
            this.graphicsDriverConfig = GraphicsDrivers.parseConfigs(graphicsDriver, graphicsDriverConfig);
            this.dxwrapper = DXWrappers.parseIdentifier(dxwrapper);
            this.dxwrapperConfig = DXWrappers.parseConfigs(dxwrapper, dxwrapperConfig);
        }

        preloaderDialog.show(R.string.starting_up);

        inputControlsManager = new InputControlsManager(this);
        xServer = new XServer(this, screenInfo);
        xServer.setWinHandler(winHandler);
        final boolean hideDesktop = !launchWithDesktop();
        xServer.windowManager.addOnWindowModificationListener(new WindowManager.OnWindowModificationListener() {
            @Override
            public void onUpdateWindowContent(Window window) {
                if (!session.isClosing() && frameRating != null && window.id == frameRatingWindowId) frameRating.update();
            }

            @Override
            public void onMapWindow(Window window) {
                if (session.isClosing()) return;
                if (!isGenerateWineprefix() && window.isRenderable() && !window.getClassName().isEmpty() && session.markWindowMapped()) {
                    sessionUi.post(() -> {
                        if (session.isClosing()) return;
                        updateCursorVisibility();
                        DiagnosticLog.event(XServerDisplayActivity.this, "STARTUP", "First renderable window mapped; startup completed");
                        sessionUi.removeCallbacks(startupWatchdog);
                        preloaderDialog.close();
                    });
                }

                if (hideDesktop && window.attributes.isViewable() && window.isDesktopWindow()) {
                    window.attributes.setViewable(false);
                    window.attributes.setEnabled(false); // Only the shell backdrop, not guest app children.
                }

                if (isFileManagerWindow(window)) explorerMaps.incrementAndGet();
                if (win32AppWorkarounds != null) win32AppWorkarounds.applyWindowWorkarounds(window);
                changeFrameRatingVisibility(window, true);
            }

            @Override
            public void onUnmapWindow(Window window) {
                if (session.isClosing()) return;
                if (isFileManagerWindow(window)) {
                    DiagnosticLog.event(XServerDisplayActivity.this, "SESSION", "File Explorer window unmapped; retaining container");
                }
                changeFrameRatingVisibility(window, false);
            }
        });

        setupUI();
        startStartupWatchdog();

        sessionWorker.execute(() -> {
            if (session.isClosing()) return;
            String stage = "setupWineSystemFiles";
            try {
                if (!isGenerateWineprefix()) {
                    stage = "setupWineSystemFiles";
                    logStartupStage(stage);
                    setupWineSystemFiles();

                    if (session.isClosing()) return;
                    stage = "extractGraphicsDriverFiles";
                    logStartupStage(stage);
                    extractGraphicsDriverFiles();

                    if (session.isClosing()) return;
                    stage = "changeWineAudioDriver";
                    logStartupStage(stage);
                    changeWineAudioDriver();
                }

                if (session.isClosing()) return;
                if (wineInfo == WineInfo.MAIN_WINE_INFO) BundledWineBus.apply(this, rootFS);
                stage = "setupXEnvironment";
                logStartupStage(stage);
                setupXEnvironment();
                logStartupStage("environment started OK");
            }
            catch (IOException | RuntimeException | LinkageError t) {
                String failedStage = stage;
                sessionUi.post(() -> failStartup(failedStage, t));
            }
        });
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.setSystemLocale(newBase));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == STUDIO_REQUEST) {
            Runnable callback = reloadStudio;
            reloadStudio = null;
            if (!session.isClosing() && resultCode == RESULT_OK && callback != null) callback.run();
        } else if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE) {
            Runnable callback = editInputControlsCallback;
            editInputControlsCallback = null;
            if (!session.isClosing() && resultCode == Activity.RESULT_OK && callback != null) callback.run();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // A notification intent (no extras) brings this session to the front. A different
        // launch request must not replace the Intent used by a running or stopping session.
        if (intent.hasExtra("container_id") || intent.getBooleanExtra("generate_wineprefix", false)) {
            AppUtils.showToast(this, R.string.container_session_busy);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) releasePointer();

        if (hasFocus && sessionOwner == this && !session.isClosing()) {
            // Keep the session in sticky immersive mode: returning from
            // dialogs, menus or another app must never leave the bars up.
            AppUtils.hideSystemUI(this);

            if (winHandler != null && clipboardManager != null && clipboardManager.hasPrimaryClip()) {
                ClipData primaryClip = clipboardManager.getPrimaryClip();
                if (primaryClip != null && primaryClip.getItemCount() > 0) {
                    CharSequence text = primaryClip.getItemAt(0).getText();
                    if (text != null) winHandler.setClipboardData(text.toString());
                }
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (surfacePaused && xServerView != null && !session.isClosing()) {
            surfacePaused = false;
            xServerView.onResume();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (sessionOwner == this && !session.isClosing()) ForegroundService.onResumeSession(this);
    }

    @Override
    public void onPause() {
        if (sessionOwner == this) ForegroundService.onPauseSession(this);
        releasePointer();
        super.onPause();
    }

    @Override
    protected void onStop() {
        // Pausing the Android surface does not SIGSTOP Wine, which can hold locks needed
        // for client disconnect or a clean shutdown. PiP remains visible and keeps rendering.
        if (xServerView != null && !surfacePaused) {
            xServerView.onPause();
            surfacePaused = true;
        }
        super.onStop();
    }

    private void releasePointer() {
        if (touchpadView == null) return;
        touchpadView.cancelPointerGestures();
        if (touchpadView.hasPointerCapture()) touchpadView.releasePointerCapture();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (sessionOwner == this && !session.isClosing()) {
            ForegroundService.setPipMode(isInPictureInPictureMode);
            edgeDrawers.closeAll();
            edgeDrawers.setVisibility(isInPictureInPictureMode ? View.GONE : View.VISIBLE);
        }
    }

    @Override
    protected void onDestroy() {
        if (sessionOwner == this) closeSession("display destroyed", true, null, null);
        if (preloaderDialog != null) preloaderDialog.close();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (session.isClosing()) return;
        if (xServerView == null || session.isStarting()) confirmExit();
        else if (edgeDrawers.hasOpenPanel() || edgeDrawers.isClosingPanels()) edgeDrawers.closeAll();
        else edgeDrawers.openInput();
    }

    enum ContainerPhase {
        STOPPED(R.string.workspace_stopped), STARTING(R.string.workspace_starting),
        RUNNING(R.string.workspace_running), STOPPING(R.string.workspace_stopping);

        final int label;
        ContainerPhase(int label) { this.label = label; }
    }

    // UI-thread snapshots only. No launcher code acquires a lease or drives teardown.
    static boolean hasContainerSession() { return sessionOwner != null; }

    static boolean isContainerPinned(int id) {
        XServerDisplayActivity owner = sessionOwner;
        return owner != null && owner.getIntent().getIntExtra("container_id", 0) == id
                && owner.isInPictureInPictureMode();
    }

    static ContainerPhase containerPhase(int id) {
        XServerDisplayActivity owner = sessionOwner;
        if (owner == null || owner.isGenerateWineprefix() || owner.getIntent().getIntExtra("container_id", 0) != id) {
            return ContainerPhase.STOPPED;
        }
        if (owner.session.isClosing()) return ContainerPhase.STOPPING;
        return owner.session.isStarting() ? ContainerPhase.STARTING : ContainerPhase.RUNNING;
    }

    public static void onSessionTaskRemoved() {
        XServerDisplayActivity owner = sessionOwner;
        if (owner != null) owner.closeSession("task removed", true, null, Activity::finish);
    }

    private void dispatchDeckAction(int item) {
        // The drawer can only be reached once setupUI() ran, but guard anyway:
        // a drawer selection with a null view must not crash.
        if (xServerView == null || session.isClosing()) return;
        final GLRenderer renderer = xServerView.getRenderer();
        edgeDrawers.closeAll();
        switch (item) {
            case R.id.menu_item_keyboard:
                AppUtils.toggleKeyboard(touchpadView);
                break;
            case R.id.menu_item_input_controls:
                showInputControlsDialog();
                break;
            case R.id.menu_item_toggle_fullscreen:
                renderer.toggleFullscreen();
                break;
            case R.id.menu_item_task_manager:
                (new TaskManagerDialog(this)).show();
                break;
            case R.id.menu_item_active_windows:
                (new ActiveWindowsDialog(this)).show();
                break;
            case R.id.menu_item_magnifier:
                if (magnifierView == null) {
                    final FrameLayout container = findViewById(R.id.FLXServerDisplay);
                    magnifierView = new MagnifierView(this);
                    magnifierView.setZoomButtonCallback((value) -> {
                        renderer.setMagnifierZoom(Mathf.clamp(renderer.getMagnifierZoom() + value, 1.0f, 3.0f));
                        magnifierView.setZoomValue(renderer.getMagnifierZoom());
                    });
                    magnifierView.setZoomValue(renderer.getMagnifierZoom());
                    magnifierView.setHideButtonCallback(() -> {
                        container.removeView(magnifierView);
                        magnifierView = null;
                    });
                    container.addView(magnifierView);
                }
                break;
            case R.id.menu_item_screen_effect:
                (new ScreenEffectDialog(this)).show();
                break;
            case R.id.menu_item_pip_mode:
                PictureInPictureParams pipParams = (new PictureInPictureParams.Builder())
                    .setAspectRatio(screenInfo.aspectRatio())
                    .build();
                enterPictureInPictureMode(pipParams);
                break;
            case R.id.menu_item_diagnostics:
                (new DiagnosticsDialog(this)).show();
                break;
            case R.id.menu_item_logs:
                if (debugDialog != null) debugDialog.show();
                break;
            case R.id.menu_item_touchpad_help:
                showTouchpadHelpDialog();
                break;
            case R.id.menu_item_file_explorer:
                openGuestFileManager();
                break;
            case R.id.menu_item_legal_notices:
                new com.oblivion.os.contentdialog.LegalNoticesDialog(this).show();
                break;
            case R.id.menu_item_exit:
                confirmExit();
                break;
        }
    }

    private static boolean isFileManagerWindow(Window window) {
        String cls = window.getClassName();
        return WineFileExplorer.MANAGED_NAME.equalsIgnoreCase(cls)
                || WineFileExplorer.LEGACY_NAME.equalsIgnoreCase(cls) || "WFM-MainWnd".equalsIgnoreCase(cls);
    }

    private void openGuestFileManager() {
        if (!winHandler.isReady()) {
            AppUtils.showToast(this, R.string.container_bridge_unavailable);
            return;
        }
        int before = explorerMaps.get();
        winHandler.exec("C:\\windows\\" + guestFileManager, null);
        sessionUi.postDelayed(() -> {
            if (!session.isClosing() && explorerMaps.get() == before) {
                DiagnosticLog.event(this, "FILE EXPLORER", "Guest File Manager requested but no new window was observed");
                AppUtils.showToast(this, R.string.file_manager_guest_open_failed);
            }
        }, 12000);
    }

    public SharedPreferences getPreferences() {
        return preferences;
    }

    private void logExtraction(String what, boolean success) {
        if (success) Log.d(LOG_TAG, "[startup] extracted " + what);
        else Log.e(LOG_TAG, "[startup] extraction FAILED: " + what);
        DiagnosticLog.event(this, "STARTUP", (success ? "Extraction completed: " : "Extraction failed: ") + what);
    }

    private void logStartupStage(String stage) {
        Log.d(LOG_TAG, "[startup] " + stage + " @ " + System.currentTimeMillis());
        DiagnosticLog.event(this, "STARTUP STAGE", stage);
    }

    private void startStartupWatchdog() {
        sessionUi.postDelayed(startupWatchdog, STARTUP_WATCHDOG_TIMEOUT_MS);
    }

    private void failStartup(String stage, Throwable error) {
        if (session.isClosing()) return;
        if (error != null) DiagnosticLog.exception(this, "STARTUP FAILURE", stage, error);
        else DiagnosticLog.event(this, "STARTUP FAILURE", stage);
        AppUtils.showToast(this, getString(R.string.container_startup_failed, stage));
        closeSession("startup failure: " + stage, false, null, Activity::finish);
    }

    private void onGuestLauncherExit(GuestProgramLauncherComponent launcher, int status) {
        if (session.isClosing()) return;
        if (isGenerateWineprefix()) {
            if (status != 0) failStartup("Wine prefix generation exit code " + status, null);
            else closeSession("Wine prefix generation complete", true, () -> {
                if (!WineInstaller.finishWineprefixInstall(wineInfo, rootFS)) {
                    throw new IllegalStateException("Could not save the generated Wine prefix");
                }
            }, Activity::finish);
            return;
        }

        switch (session.onLauncherExit(status)) {
            case REPORT_FAILURE:
                if (session.isStarting()) failStartup("Wine/Box64 exit code " + status, null);
                else {
                    AppUtils.showToast(this, getString(R.string.container_runtime_exit, status));
                    closeSession("runtime exitCode=" + status, false, null, Activity::finish);
                }
                break;
            case WAIT_FOR_WINE:
                // A Windows client can fail or finish before wineserver. Only the
                // Wine prefix is authoritative once a desktop/window has mapped.
                sessionWorker.execute(() -> {
                    if (session.isClosing()) return;
                    try {
                        DiagnosticLog.event(this, "SESSION", "Launcher exited cleanly; observing wineserver for this prefix");
                        launcher.waitForWineSession(serverStatus -> sessionUi.post(() -> {
                            if (session.isClosing()) return;
                            if (serverStatus != 0) {
                                DiagnosticLog.event(this, "SESSION", "Wine wait failed, leaving the session available for explicit Exit");
                                AppUtils.showToast(this, R.string.container_session_monitor_failed);
                                return;
                            }
                            AppUtils.showToast(this, R.string.container_session_ended);
                            closeSession("Wine prefix ended (launcher status=" + status + ")", false, null, Activity::finish);
                        }));
                    }
                    catch (IOException | RuntimeException e) {
                        DiagnosticLog.exception(this, "SESSION", "Wine session monitor unavailable", e);
                        sessionUi.post(() -> {
                            if (!session.isClosing()) AppUtils.showToast(this, R.string.container_session_monitor_failed);
                        });
                    }
                });
                break;
        }
    }

    private void confirmExit() {
        if (!session.isClosing()) ContentDialog.confirm(this, R.string.confirm_container_exit,
                () -> closeSession("user exit", true, null, Activity::finish));
    }

    private void closeSession(String reason, boolean graceful, Runnable afterStop,
                              java.util.function.Consumer<XServerDisplayActivity> complete) {
        if (!session.beginClose()) return;
        sessionUi.removeCallbacks(startupWatchdog);
        editInputControlsCallback = null;
        releasePointer();
        if (edgeDrawers != null) {
            edgeDrawers.closeAll();
            edgeDrawers.setVisibility(View.GONE);
        }
        if (debugDialog != null) {
            ProcessHelper.removeDebugCallback(debugDialog);
            debugDialog.dismiss();
        }
        if (preloaderDialog != null) {
            preloaderDialog.close();
            preloaderDialog.setOnBack(null);
            if (complete != null) preloaderDialog.show(isGenerateWineprefix() && afterStop != null
                    ? R.string.finishing_installation : R.string.container_session_stopping);
        }
        DiagnosticLog.event(this, "SESSION", "Closing container: " + reason);
        // Never join X connector/native threads, wait for Wine or stop its servers on the UI thread.
        sessionWorker.execute(() -> {
            boolean clean = true;
            try {
                if (environment != null) {
                    GuestProgramLauncherComponent launcher = environment.getComponent(GuestProgramLauncherComponent.class);
                    if (launcher != null) clean = teardownPhase("Wine", () -> launcher.shutdownWineSession(graceful));
                }
                clean &= teardownStep("WinHandler", winHandler::stop);
                if (win32AppWorkarounds != null) clean &= teardownStep("workarounds", win32AppWorkarounds::stop);
                if (environment != null) clean &= teardownPhase("environment", environment::stopEnvironmentComponents);
                if (clean && afterStop != null) clean = teardownStep("prefix finalization", afterStop);
            }
            finally {
                environment = null;
                if (isGenerateWineprefix() && rootFS != null) {
                    clean &= teardownStep("installer cleanup", () -> WineInstaller.discardStaging(rootFS, wineInfo));
                }
                final boolean completedCleanly = clean;
                sessionUi.post(() -> {
                    try { ForegroundService.stopSession(this); }
                    finally {
                        if (sessionOwner == this) sessionOwner = null;
                        runtimeLease.close();
                    }
                    DiagnosticLog.event(this, "SESSION", completedCleanly ? "Container teardown complete" : "Container teardown completed with errors");
                    if (preloaderDialog != null) preloaderDialog.close();
                    if (complete == null || isDestroyed() || isFinishing()) return;
                    if (completedCleanly) complete.accept(this);
                    else {
                        AppUtils.showToast(this, R.string.container_session_cleanup_failed);
                        finish();
                    }
                });
            }
        });
        sessionWorker.shutdown();
    }

    private boolean teardownStep(String stage, Runnable step) {
        return teardownPhase(stage, () -> { step.run(); return true; });
    }

    private boolean teardownPhase(String stage, java.util.function.BooleanSupplier phase) {
        try { return phase.getAsBoolean(); }
        catch (RuntimeException | LinkageError e) {
            DiagnosticLog.exception(this, "SESSION", "Teardown failed: " + stage, e);
            return false;
        }
    }

    private void setupWineSystemFiles() {
        String appVersion = String.valueOf(AppUtils.getVersionCode(this));
        String rfsVersion = String.valueOf(rootFS.getVersion());
        boolean containerDataChanged = false;

        boolean wineprefixWasUpdated = WineUtils.isWineprefixWasUpdated(container);
        if (!container.getExtra("appVersion").equals(appVersion) || !container.getExtra("rfsVersion").equals(rfsVersion) || wineprefixWasUpdated) {
            Log.d(LOG_TAG, "[startup] applyGeneralPatches (appVersion/rfsVersion changed or wineprefix updated)");
            applyGeneralPatches(container);
            container.putExtra("appVersion", appVersion);
            container.putExtra("rfsVersion", rfsVersion);
            containerDataChanged = true;
        }

        Log.d(LOG_TAG, "[startup] verifyUserRegistry");
        if (verifyUserRegistry()) containerDataChanged = true;
        Log.d(LOG_TAG, "[startup] extractDXWrapperFiles");
        if (extractDXWrapperFiles()) containerDataChanged = true;

        if (!wincomponents.equals(container.getExtra("wincomponents"))) {
            Log.d(LOG_TAG, "[startup] extractWinComponentFiles");
            extractWinComponentFiles();
            container.putExtra("wincomponents", wincomponents);
            containerDataChanged = true;
        }

        String desktopTheme = container.getDesktopTheme();
        String desktopThemeCacheKey = WineThemeManager.getCacheKey(container, xServer.screenInfo);
        if (!desktopThemeCacheKey.equals(container.getExtra("desktopTheme"))) {
            Log.d(LOG_TAG, "[startup] applyWineTheme");
            if (WineThemeManager.apply(this, container, new WineThemeManager.ThemeInfo(desktopTheme), xServer.screenInfo)) {
                container.putExtra("desktopTheme", desktopThemeCacheKey);
                containerDataChanged = true;
            }
        }

        if (launchWithDesktop()) WineUtils.enableDesktopShell(container);
        WineFileExplorer.installBranding(this, container);
        guestFileManager = WineFileExplorer.installManaged(this, container);
        WineStartMenuCreator.create(this, container, guestFileManager);
        WineUtils.createDosdevicesSymlinks(container, true);

        String startupSelection = String.valueOf(container.getStartupSelection());
        if (!startupSelection.equals(container.getExtra("startupSelection")) || wineprefixWasUpdated) {
            WineUtils.changeServicesStatus(container, container.getStartupSelection());
            container.putExtra("startupSelection", startupSelection);
            containerDataChanged = true;
        }

        boolean openAndroidBrowserFromWine = preferences.getBoolean("open_android_browser_from_wine", true);
        String openAndroidBrowserFromWineStr = openAndroidBrowserFromWine ? "t" : "f";
        if (!openAndroidBrowserFromWineStr.equals(container.getExtra("openAndroidBrowserFromWine")) || wineprefixWasUpdated) {
            WineUtils.changeBrowsersRegistryKey(container, openAndroidBrowserFromWine);
            container.putExtra("openAndroidBrowserFromWine", openAndroidBrowserFromWineStr);
            containerDataChanged = true;
        }

        if (containerDataChanged) container.saveData();
    }

    private void setupXEnvironment() throws IOException {
        Log.d(LOG_TAG, "[startup] setupXEnvironment: root=" + rootFS.getRootDir().getPath());
        String rootPath = rootFS.getRootDir().getPath();
        envVars.put("MESA_DEBUG", "silent");
        envVars.put("MESA_NO_ERROR", "1");
        envVars.put("WINEPREFIX", rootPath+RootFS.WINEPREFIX);
        envVars.put("WINE_DO_NOT_CREATE_DXGI_DEVICE_MANAGER", "1");

        boolean enableWineDebug = preferences.getBoolean("enable_wine_debug", false);
        String wineDebugChannels = preferences.getString("wine_debug_channels", SettingsFragment.DEFAULT_WINE_DEBUG_CHANNELS);
        envVars.put("WINEDEBUG", enableWineDebug && !wineDebugChannels.isEmpty() ? "+"+wineDebugChannels.replace(",", ",+") : "-all");

        FileUtils.clear(rootFS.getTmpDir());

        GuestProgramLauncherComponent guestProgramLauncherComponent = new GuestProgramLauncherComponent();

        if (container != null) {
            if (container.getHUDMode() == FrameRating.Mode.FULL.ordinal()) envVars.put("X11_WND_GPU_INFO", "1");

            // Wine Explorer owns Shell_TrayWnd, its Start button and the work area.
            // The special nogui mode is only for launching an individual program.
            String desktopName = launchWithDesktop() ? "shell" : "nogui";
            DiagnosticLog.event(this, "DESKTOP", "Wine desktop mode=" + desktopName + "; size=" + xServer.screenInfo);
            String guestExecutable = "wine explorer /desktop="+desktopName+","+xServer.screenInfo+" "+getWineStartCommand();
            guestProgramLauncherComponent.setGuestExecutable(guestExecutable);

            envVars.putAll(container.getEnvVars());
            if (shortcut != null) envVars.putAll(shortcut.getExtra("envVars"));
            if (!envVars.has("WINEESYNC")) envVars.put("WINEESYNC", "1");

            guestProgramLauncherComponent.setBox64Preset(shortcut != null ? shortcut.getExtra("box64Preset", container.getBox64Preset()) : container.getBox64Preset());
        }

        environment = new XEnvironment(this, rootFS);
        environment.addComponent(new SysVSharedMemoryComponent(xServer, UnixSocketConfig.create(rootPath, UnixSocketConfig.SYSVSHM_SERVER_PATH)));
        environment.addComponent(new XServerComponent(xServer, UnixSocketConfig.create(rootPath, UnixSocketConfig.XSERVER_PATH)));
        environment.addComponent(new NetworkInfoUpdateComponent());

        if (audioDriver.equals(AudioDrivers.ALSA)) {
            envVars.put("ANDROID_ALSA_SERVER", rootPath+UnixSocketConfig.ALSA_SERVER_PATH);
            envVars.put("ANDROID_ASERVER_USE_SHM", ALSAClient.USE_SHARED_MEMORY ? "true" : "false");

            ALSAClient.Options options = ALSAClient.Options.fromKeyValueSet(audioDriverConfig);
            environment.addComponent(new ALSAServerComponent(UnixSocketConfig.create(rootPath, UnixSocketConfig.ALSA_SERVER_PATH), options));
        }
        else if (audioDriver.equals(AudioDrivers.PULSEAUDIO)) {
            PulseAudioComponent pulseAudioComponent = new PulseAudioComponent(UnixSocketConfig.create(rootPath, UnixSocketConfig.PULSE_SERVER_PATH));
            envVars.put("PULSE_SERVER", rootPath+UnixSocketConfig.PULSE_SERVER_PATH);

            if (!audioDriverConfig.isEmpty()) {
                envVars.put("PULSE_LATENCY_MSEC", audioDriverConfig.getInt("latencyMillis", AudioDriverConfigDialog.DEFAULT_LATENCY_MILLIS));
                pulseAudioComponent.setVolume(audioDriverConfig.getFloat("volume", AudioDriverConfigDialog.DEFAULT_VOLUME));
                pulseAudioComponent.setPerformanceMode(audioDriverConfig.getInt("performanceMode", AudioDriverConfigDialog.DEFAULT_PERFORMANCE_MODE));
            }
            else envVars.put("PULSE_LATENCY_MSEC", AudioDriverConfigDialog.DEFAULT_LATENCY_MILLIS);
            environment.addComponent(pulseAudioComponent);
        }

        if (graphicsDriver[0].equals(GraphicsDrivers.VORTEK)) {
            VortekRendererComponent.Options options = VortekRendererComponent.Options.fromKeyValueSet(this, graphicsDriverConfig[0]);
            VortekRendererComponent vortekRendererComponent = new VortekRendererComponent(xServer, UnixSocketConfig.create(rootPath, UnixSocketConfig.VORTEK_SERVER_PATH), options);
            environment.addComponent(vortekRendererComponent);
        }
        if (graphicsDriver[1].equals(GraphicsDrivers.VIRGL)) {
            environment.addComponent(new VirGLRendererComponent(xServer, UnixSocketConfig.create(rootPath, UnixSocketConfig.VIRGL_SERVER_PATH)));
        }

        guestProgramLauncherComponent.setEnvVars(envVars);
        guestProgramLauncherComponent.setTerminationCallback(status -> sessionUi.post(
                () -> onGuestLauncherExit(guestProgramLauncherComponent, status)));
        environment.addComponent(guestProgramLauncherComponent);

        if (isGenerateWineprefix()) {
            if (wineInfo == null) throw new IllegalArgumentException("Missing Wine installation information");
            WineInstaller.generateWineprefix(wineInfo, environment, envVars);
        }
        if (overrideEnvVars != null) {
            envVars.putAll(overrideEnvVars);
            overrideEnvVars = null;
        }
        Log.d(LOG_TAG, "[startup] starting environment components");
        if (session.isClosing()) return;
        if (!isGenerateWineprefix()) winHandler.start();
        environment.startEnvironmentComponents(session::isClosing);
        envVars.clear();
        graphicsDriver = null;
        dxwrapperConfig = null;
        graphicsDriverConfig = null;
        audioDriver = null;
        audioDriverConfig = null;
        wincomponents = null;
    }

    private boolean launchWithDesktop() {
        return shortcut == null && (!getIntent().hasExtra("exec_path") || getIntent().getBooleanExtra(OPEN_GUEST_DOCUMENT, false));
    }

    private void setupUI() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        xServerView = new XServerView(this, xServer);
        final GLRenderer renderer = xServerView.getRenderer();
        renderer.setCursorVisible(false);
        renderer.setCursorColor(preferences.getInt("cursor_color", 0xffffff));
        renderer.setCursorScale(preferences.getFloat("cursor_scale", 1.0f));
        renderer.setForceWindowsFullscreen(shortcut != null && shortcut.getExtra("forceFullscreen", "0").equals("1"));

        xServer.setRenderer(renderer);
        rootView.addView(xServerView);

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        boolean capturePointerOnExternalMouse = preferences.getBoolean("capture_pointer_on_external_mouse", true);
        touchpadView = new TouchpadView(this, xServer, capturePointerOnExternalMouse);
        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setMoveCursorToTouchpoint(preferences.getBoolean("move_cursor_to_touchpoint", launchWithDesktop()));
        touchpadView.setLongPressDragEnabled(preferences.getBoolean(LONG_PRESS_DRAG, launchWithDesktop()));
        applyMenuGesture();
        rootView.addView(touchpadView);

        inputControlsView = new InputControlsView(this);
        inputControlsView.setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
        inputControlsView.setTouchpadView(touchpadView);
        inputControlsView.setXServer(xServer);
        inputControlsView.setVisibility(View.GONE);
        rootView.addView(inputControlsView);

        if (container != null && container.getHUDMode() != FrameRating.Mode.DISABLED.ordinal()) {
            frameRating = new FrameRating(this);
            frameRating.setMode(FrameRating.Mode.values()[container.getHUDMode()]);
            frameRating.setVisibility(View.GONE);
            rootView.addView(frameRating);
        }

        if (shortcut != null) {
            String controlsProfile = shortcut.getExtra("controlsProfile");
            if (!controlsProfile.isEmpty()) {
                ControlsProfile profile = inputControlsManager.getProfile(Integer.parseInt(controlsProfile));
                if (profile != null) showInputControls(profile);
            }
        }

        if (MainActivity.DEBUG_MODE) rootView.addView(AppUtils.createDebugMsgTextView(this));
        populateSessionDeck();
        edgeDrawers.setVisibility(View.VISIBLE);
        AppUtils.observeSoftKeyboardVisibility(findViewById(R.id.SessionRoot), renderer::setScreenOffsetYRelativeToCursor);
    }

    private void applyMenuGesture() {
        touchpadView.setFourFingersTapCallback(preferences.getBoolean(MENU_GESTURE, true) ? edgeDrawers::openInput : null);
    }

    private void populateSessionDeck() {
        SessionControlDeck deck = new SessionControlDeck(findViewById(R.id.NavigationView), findViewById(R.id.SessionActions));
        android.widget.LinearLayout input = deck.input(), mouse = deck.mouse(), gestures = deck.gestures(), actions = deck.session();
        deck.action(input, R.id.menu_item_keyboard, R.string.keyboard, R.drawable.icon_keyboard, () -> dispatchDeckAction(R.id.menu_item_keyboard));
        deck.section(input, R.string.deck_layout);
        android.widget.TextView profileStatus = deck.note(input, R.id.DeckProfileStatus, getText(R.string.deck_profile_off));
        deck.action(input, R.id.menu_item_input_controls, R.string.deck_profiles, R.drawable.ic_workspace_inputs,
                () -> dispatchDeckAction(R.id.menu_item_input_controls));
        deck.action(input, R.id.DeckStudio, R.string.deck_studio, R.drawable.ic_workspace_settings, this::openGuestStudio);
        androidx.appcompat.widget.SwitchCompat show = deck.toggle(input, R.id.CBShowTouchscreenControls, R.string.deck_show_controls);
        androidx.appcompat.widget.SwitchCompat relative = deck.toggle(mouse, R.id.CBRelativeMouseMovement, R.string.relative_mouse_movement);
        androidx.appcompat.widget.SwitchCompat absolute = deck.toggle(mouse, View.NO_ID, R.string.deck_absolute);
        final boolean[] syncing = {false};
        show.setOnCheckedChangeListener((view, checked) -> {
            if (!syncing[0]) { inputControlsView.setShowTouchscreenControls(checked); inputControlsView.invalidate(); }
        });
        relative.setOnCheckedChangeListener((view, checked) -> {
            if (!syncing[0]) { releasePointer(); xServer.setRelativeMouseMovement(checked); }
        });
        absolute.setOnCheckedChangeListener((view, checked) -> {
            if (!syncing[0]) {
                releasePointer();
                touchpadView.setMoveCursorToTouchpoint(checked);
                preferences.edit().putBoolean("move_cursor_to_touchpoint", checked).apply();
            }
        });
        deck.slider(mouse, R.id.DeckCursorSpeed, 10, 200, 5, Math.round(globalCursorSpeed * 100),
                value -> getString(R.string.deck_cursor_value, value), value -> {
                    globalCursorSpeed = value / 100f;
                    ControlsProfile active = inputControlsView.getProfile();
                    touchpadView.setSensitivity(globalCursorSpeed * (active == null ? 1f : active.getCursorSpeed()));
                    preferences.edit().putFloat("cursor_speed", globalCursorSpeed).apply();
                });
        androidx.appcompat.widget.SwitchCompat drag = deck.toggle(gestures, R.id.DeckLongPressDrag, R.string.deck_drag);
        drag.setChecked(preferences.getBoolean(LONG_PRESS_DRAG, launchWithDesktop()));
        drag.setOnCheckedChangeListener((view, checked) -> {
            releasePointer();
            touchpadView.setLongPressDragEnabled(checked);
            preferences.edit().putBoolean(LONG_PRESS_DRAG, checked).apply();
        });
        androidx.appcompat.widget.SwitchCompat gesture = deck.toggle(gestures, R.id.DeckFourFingerMenu, R.string.deck_four_fingers);
        gesture.setChecked(preferences.getBoolean(MENU_GESTURE, true));
        gesture.setOnCheckedChangeListener((view, checked) -> {
            preferences.edit().putBoolean(MENU_GESTURE, checked).apply();
            applyMenuGesture();
        });
        deck.action(gestures, R.id.menu_item_touchpad_help, R.string.touchpad_help, R.drawable.ic_workspace_about,
                () -> dispatchDeckAction(R.id.menu_item_touchpad_help));

        if (!isGenerateWineprefix()) deck.action(actions, R.id.menu_item_file_explorer, R.string.open_file_explorer,
                R.drawable.icon_popup_menu_file_manager, () -> dispatchDeckAction(R.id.menu_item_file_explorer));
        deck.action(actions, R.id.menu_item_pip_mode, R.string.pip_mode, R.drawable.icon_pip_mode,
                () -> dispatchDeckAction(R.id.menu_item_pip_mode));
        deck.action(actions, R.id.menu_item_active_windows, R.string.active_windows, R.drawable.icon_active_windows,
                () -> dispatchDeckAction(R.id.menu_item_active_windows));
        deck.action(actions, R.id.menu_item_exit, R.string.exit, R.drawable.icon_exit, () -> dispatchDeckAction(R.id.menu_item_exit));
        deck.section(actions, R.string.deck_display);
        android.widget.TextView resolution = deck.note(actions, R.id.DeckResolution, getString(R.string.deck_resolution, screenInfo.toString()));
        deck.action(actions, R.id.menu_item_toggle_fullscreen, R.string.deck_fit_fill, R.drawable.icon_fullscreen,
                () -> dispatchDeckAction(R.id.menu_item_toggle_fullscreen));
        deck.action(actions, R.id.menu_item_screen_effect, R.string.screen_effect, R.drawable.icon_screen_effect,
                () -> dispatchDeckAction(R.id.menu_item_screen_effect));
        deck.action(actions, R.id.menu_item_magnifier, R.string.magnifier, R.drawable.icon_magnifier,
                () -> dispatchDeckAction(R.id.menu_item_magnifier));
        deck.note(actions, View.NO_ID, getText(R.string.deck_resolution_note));
        deck.section(actions, R.string.performance);
        android.widget.TextView runtime = deck.note(actions, R.id.DeckRuntime, "");
        deck.action(actions, R.id.menu_item_task_manager, R.string.task_manager, R.drawable.icon_task_manager,
                () -> dispatchDeckAction(R.id.menu_item_task_manager));
        deck.section(actions, R.string.settings);
        android.widget.LinearLayout handleOptions = new android.widget.LinearLayout(this);
        handleOptions.setId(R.id.DeckHandleOptions);
        handleOptions.setOrientation(android.widget.LinearLayout.VERTICAL);
        handleOptions.setVisibility(View.GONE);
        deck.action(actions, R.id.menu_item_handle_settings, R.string.handle_appearance, R.drawable.ic_workspace_settings, () -> {
            boolean expand = handleOptions.getVisibility() != View.VISIBLE;
            handleOptions.setVisibility(expand ? View.VISIBLE : View.GONE);
            findViewById(R.id.menu_item_handle_settings).setSelected(expand);
        });
        actions.addView(handleOptions, new android.widget.LinearLayout.LayoutParams(-1, -2));
        deck.slider(handleOptions, R.id.DeckHandleSize, 48, 72, 1, edgeDrawers.getHandleSize(),
                value -> getString(R.string.deck_handle_size_value, value), edgeDrawers::setHandleSize);
        deck.slider(handleOptions, R.id.DeckHandleOpacity, 45, 100, 1, edgeDrawers.getHandleOpacity(),
                value -> getString(R.string.deck_handle_opacity_value, value), edgeDrawers::setHandleOpacity);
        deck.action(handleOptions, R.id.DeckResetHandle, R.string.deck_reset_handle, R.drawable.ic_workspace_home, edgeDrawers::resetHandlePosition);
        deck.section(actions, R.string.deck_help_diagnostics);
        deck.action(actions, R.id.menu_item_diagnostics, R.string.diagnostics, R.drawable.ic_workspace_diagnostics,
                () -> dispatchDeckAction(R.id.menu_item_diagnostics));
        if (debugDialog != null) deck.action(actions, R.id.menu_item_logs, R.string.logs, R.drawable.icon_debug,
                () -> dispatchDeckAction(R.id.menu_item_logs));
        deck.action(actions, R.id.menu_item_legal_notices, R.string.legal_notices, R.drawable.ic_workspace_about,
                () -> dispatchDeckAction(R.id.menu_item_legal_notices));
        edgeDrawers.setOnOpen(() -> {
            releasePointer();
            ControlsProfile active = inputControlsView.getProfile();
            profileStatus.setText(active == null ? getText(R.string.deck_profile_off) : getString(R.string.deck_profile_active, active.getName()));
            resolution.setText(getString(R.string.deck_resolution, screenInfo.toString()));
            String wine = container != null ? container.getWineVersion() : (wineInfo != null ? wineInfo.toString() : "—");
            runtime.setText(getString(R.string.deck_performance_info, wine, preferences.getString("current_box64_version", "—")));
            syncing[0] = true;
            show.setEnabled(active != null);
            show.setChecked(active != null && inputControlsView.isShowTouchscreenControls());
            relative.setChecked(xServer.isRelativeMouseMovement());
            absolute.setChecked(touchpadView.isMoveCursorToTouchpoint());
            syncing[0] = false;
        });
    }

    private void openGuestStudio() {
        edgeDrawers.closeAll();
        ControlsProfile active = inputControlsView.getProfile();
        if (active == null) {
            Intent manage = new Intent(this, MainActivity.class).putExtra("edit_input_controls", true);
            editInputControlsCallback = () -> inputControlsManager.loadProfiles(true);
            startActivityForResult(manage, MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE);
            return;
        }
        int id = active.id;
        reloadStudio = () -> {
            inputControlsManager.loadProfiles(true);
            ControlsProfile edited = inputControlsManager.getProfile(id);
            if (edited != null) showInputControls(edited);
        };
        startActivityForResult(new Intent(this, ControlsEditorActivity.class).putExtra("profile_id", id), STUDIO_REQUEST);
    }

    private void showInputControlsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.input_controls_dialog);
        dialog.setTitle(R.string.input_controls);
        dialog.setIcon(R.drawable.icon_input_controls);

        final Spinner sProfile = dialog.findViewById(R.id.SProfile);
        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- "+getString(R.string.disabled)+" --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id) selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            sProfile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, profileItems));
            sProfile.setSelection(selectedPosition);
        };
        loadProfileSpinner.run();

        final CheckBox cbRelativeMouseMovement = dialog.findViewById(R.id.CBRelativeMouseMovement);
        cbRelativeMouseMovement.setChecked(xServer.isRelativeMouseMovement());

        final CheckBox cbShowTouchscreenControls = dialog.findViewById(R.id.CBShowTouchscreenControls);
        cbShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());

        dialog.findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("edit_input_controls", true);
            intent.putExtra("selected_profile_id", position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0);
            editInputControlsCallback = () -> {
                hideInputControls();
                inputControlsManager.loadProfiles(true);
                loadProfileSpinner.run();
            };
            startActivityForResult(intent, MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE);
        });

        dialog.setOnConfirmCallback(() -> {
            releasePointer();
            xServer.setRelativeMouseMovement(cbRelativeMouseMovement.isChecked());
            inputControlsView.setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            }
            else hideInputControls();
        });

        dialog.show();
    }

    private void showInputControls(ControlsProfile profile) {
        releasePointer();
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.requestFocus();
        inputControlsView.setProfile(profile);

        touchpadView.setSensitivity(profile.getCursorSpeed() * globalCursorSpeed);
        touchpadView.setPointerButtonRightEnabled(false);

        touchpadView.setEnabled(!profile.isDisableMouseInput());
        updateCursorVisibility();

        inputControlsView.invalidate();
    }

    private void hideInputControls() {
        releasePointer();
        inputControlsView.setShowTouchscreenControls(true);
        inputControlsView.setVisibility(View.GONE);
        inputControlsView.setProfile(null);

        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setPointerButtonLeftEnabled(true);
        touchpadView.setPointerButtonRightEnabled(true);

        touchpadView.setEnabled(true);
        updateCursorVisibility();

        inputControlsView.invalidate();
    }

    private void updateCursorVisibility() {
        ControlsProfile profile = inputControlsView.getProfile();
        xServerView.getRenderer().setCursorVisible(profile == null || profile.isCursorVisible());
    }

    private void extractGraphicsDriverFiles() {
        envVars.put("vblank_mode", "0");

        String cacheId = "";
        if (graphicsDriver[0].equals(GraphicsDrivers.TURNIP)) {
            cacheId += graphicsDriver[0]+"-"+graphicsDriverConfig[0].get("version", DefaultVersion.TURNIP);
        }
        else cacheId += graphicsDriver[0]+"-"+DefaultVersion.valueOf(graphicsDriver[0]);
        cacheId += "-"+graphicsDriver[1]+"-"+DefaultVersion.valueOf(graphicsDriver[1]);

        String currentGraphicsDriver = preferences.getString("current_graphics_driver", "");
        boolean changed = !cacheId.equals(currentGraphicsDriver);
        File rootDir = rootFS.getRootDir();
        File libDir = rootFS.getLibDir();

        if (changed) {
            FileUtils.delete(new File(libDir, "libvulkan_freedreno.so"));
            FileUtils.delete(new File(libDir, "libvulkan_vortek.so"));
            FileUtils.delete(new File(libDir, "libGL.so.1.7.0"));

            File vulkanICDDir = new File(rootDir, "/usr/share/vulkan/icd.d");
            FileUtils.delete(vulkanICDDir);
            vulkanICDDir.mkdirs();

            preferences.edit().putString("current_graphics_driver", cacheId).apply();
        }

        if (graphicsDriver[0].equals(GraphicsDrivers.TURNIP)) {
            TurnipConfigDialog.setEnvVars(this, graphicsDriverConfig[0], envVars);

            if (changed) {
                String version = graphicsDriverConfig[0].get("version", DefaultVersion.TURNIP);
                GeneralComponents.extractFile(GeneralComponents.Type.TURNIP, this, version, DefaultVersion.TURNIP);
                // GeneralComponents.extractFile has no success signal; log the intended target so a silent no-op is visible in the log.
                Log.d(LOG_TAG, "[startup] turnip extract requested: " + version);
            }
        }
        else if (graphicsDriver[0].equals(GraphicsDrivers.VORTEK) && (changed || MainActivity.DEBUG_MODE)) {
            logExtraction("vortek " + DefaultVersion.VORTEK, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/vortek-" + DefaultVersion.VORTEK + ".tzst", rootDir));
        }

        switch (graphicsDriver[1]) {
            case GraphicsDrivers.ZINK:
                envVars.put("GALLIUM_DRIVER", "zink");
                envVars.put("ZINK_CONTEXT_THREADED", "1");
                if (graphicsDriver[0].equals(GraphicsDrivers.VORTEK)) envVars.put("MESA_GL_VERSION_OVERRIDE", "3.3");

                if (changed) logExtraction("zink " + DefaultVersion.ZINK, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/zink-"+DefaultVersion.ZINK+".tzst", rootDir));
                break;
            case GraphicsDrivers.VIRGL:
                envVars.put("GALLIUM_DRIVER", "virpipe");
                envVars.put("VIRGL_NO_READBACK", "true");
                envVars.put("VIRGL_SERVER_PATH", rootDir+UnixSocketConfig.VIRGL_SERVER_PATH);
                VirGLConfigDialog.setEnvVars(graphicsDriverConfig[1], envVars);

                if (changed) logExtraction("virgl " + DefaultVersion.VIRGL, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/virgl-"+DefaultVersion.VIRGL+".tzst", rootDir));
                break;
            case GraphicsDrivers.GLADIO:
                envVars.put("GLADIO_NO_ERROR", "1");

                if (changed || MainActivity.DEBUG_MODE) logExtraction("gladio " + DefaultVersion.GLADIO, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/gladio-"+DefaultVersion.GLADIO+".tzst", rootDir));
                break;
        }
    }

    private void showTouchpadHelpDialog() {
        ContentDialog dialog = new ContentDialog(this, R.layout.touchpad_help_dialog);
        dialog.setTitle(R.string.touchpad_help);
        dialog.setIcon(R.drawable.icon_help);
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        // winHandler/touchpadView are null when setupUI() was skipped
        // (wineprefix update path) — don't NPE on stray motion events.
        if (edgeDrawers != null && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
                && edgeDrawers.coversPoint(event.getRawX(), event.getRawY())) return super.dispatchGenericMotionEvent(event);
        if (!session.isClosing() && touchpadView != null && hasWindowFocus() &&
                (winHandler.onGenericMotionEvent(event) || touchpadView.onExternalMouseEvent(event))) return true;
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Same as above: before setupUI() these fields are null and a key press
        // (e.g. holding MENU or BACK) would otherwise crash with an NPE.
        if (session.isClosing() || inputControlsView == null || xServer == null) return super.dispatchKeyEvent(event);
        if (edgeDrawers.hasOpenPanel() || edgeDrawers.isClosingPanels()) {
            // Let an already-pressed guest key release while keeping new keys on the native deck.
            if (event.getAction() == KeyEvent.ACTION_UP && event.getKeyCode() != KeyEvent.KEYCODE_BACK) {
                if (!inputControlsView.onKeyEvent(event) && !winHandler.onKeyEvent(event)) xServer.keyboard.onKeyEvent(event);
            }
            return super.dispatchKeyEvent(event);
        }
        return (!inputControlsView.onKeyEvent(event) && !winHandler.onKeyEvent(event) && xServer.keyboard.onKeyEvent(event)) ||
               (!ExternalController.isGameController(event.getDevice()) && super.dispatchKeyEvent(event));
    }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    private boolean extractDXWrapperFiles() {
        String cacheId = "";
        if (dxwrapper.equals(DXWrappers.DXVK)) {
            DXVKConfigDialog.setEnvVars(this, dxwrapperConfig[0], envVars);
            WineD3DConfigDialog.setEnvVars(new KeyValueSet(), envVars);
            cacheId += dxwrapper+"-"+dxwrapperConfig[0].get("version", DefaultVersion.DXVK(graphicsDriver[0]));
        }
        else if (dxwrapper.equals(DXWrappers.WINED3D)) {
            WineD3DConfigDialog.setEnvVars(dxwrapperConfig[0], envVars);
            cacheId += dxwrapper+"-"+dxwrapperConfig[0].get("version", DefaultVersion.WINED3D);
        }

        String ddrawWrapper = dxwrapperConfig[0].get("ddrawWrapper", DXWrappers.WINED3D);
        cacheId += "-"+DXWrappers.VKD3D+"-"+dxwrapperConfig[1].get("version", DefaultVersion.VKD3D)+"-"+ddrawWrapper;
        boolean changed = !cacheId.equals(container.getExtra("dxwrapper"));
        VKD3DConfigDialog.setEnvVars(dxwrapperConfig[1], envVars);

        if (ddrawWrapper.equals(DXWrappers.CNC_DDRAW)) envVars.put("CNC_DDRAW_CONFIG_FILE", "C:\\ProgramData\\cnc-ddraw\\ddraw.ini");

        if (!changed) return false;
        container.putExtra("dxwrapper", cacheId);

        File rootDir = rootFS.getRootDir();
        File windowsDir = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/windows");

        if (dxwrapper.equals(DXWrappers.WINED3D)) {
            String version = dxwrapperConfig[0].get("version", DefaultVersion.WINED3D);
            if (version.equals(WineInfo.MAIN_WINE_VERSION)) {
                final String[] dlls = {"d3d8.dll", "d3d9.dll", "d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll", "d3d12core.dll", "dxgi.dll", "ddraw.dll", "wined3d.dll"};
                restoreBuiltinDllFiles(dlls);
            }
            else GeneralComponents.extractFile(GeneralComponents.Type.WINED3D, this, version, DefaultVersion.WINED3D);
        }
        else if (dxwrapper.equals(DXWrappers.DXVK)) {
            final boolean[] hasD3D8DllFile = {false};
            final boolean[] hasD3D10DllFile = {false};

            GeneralComponents.extractFile(GeneralComponents.Type.DXVK, this, dxwrapperConfig[0].get("version"), DefaultVersion.DXVK(graphicsDriver[0]), (destination, size) -> {
                String name = destination.getName();
                if (name.equals("d3d10.dll")) {
                    hasD3D10DllFile[0] = true;
                }
                else if (name.equals("d3d8.dll")) {
                    hasD3D8DllFile[0] = true;
                }
                return destination;
            });

            if (!hasD3D8DllFile[0]) {
                logExtraction("d8vk " + DefaultVersion.D8VK, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/d8vk-"+DefaultVersion.D8VK+".tzst", windowsDir));
            }
            if (!hasD3D10DllFile[0]) restoreBuiltinDllFiles("d3d10.dll", "d3d10_1.dll");
        }

        GeneralComponents.extractFile(GeneralComponents.Type.VKD3D, this, dxwrapperConfig[1].get("version"), DefaultVersion.VKD3D);

        File containerSysWoW64Dir = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/windows/syswow64");
        FileUtils.delete(new File(containerSysWoW64Dir, "ddraw_.dll"));

        switch (ddrawWrapper) {
            case DXWrappers.CNC_DDRAW:
                final String assetDir = "dxwrapper/cnc-ddraw-"+DefaultVersion.CNC_DDRAW;
                File configFile = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/ProgramData/cnc-ddraw/ddraw.ini");
                if (!configFile.isFile()) FileUtils.copy(this, assetDir+"/ddraw.ini", configFile);
                File shadersDir = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/ProgramData/cnc-ddraw/Shaders");
                FileUtils.delete(shadersDir);
                FileUtils.copy(this, assetDir+"/Shaders", shadersDir);
                logExtraction("cnc-ddraw " + DefaultVersion.CNC_DDRAW, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, assetDir+"/ddraw.tzst", windowsDir));
                break;
            case DXWrappers.D7VK:
                restoreBuiltinDllFiles("ddraw.dll");
                (new File(containerSysWoW64Dir, "ddraw.dll")).renameTo(new File(containerSysWoW64Dir, "ddraw_.dll"));
                logExtraction("d7vk " + DefaultVersion.D7VK, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/d7vk-"+DefaultVersion.D7VK+".tzst", windowsDir));
                break;
            default:
                restoreBuiltinDllFiles("ddraw.dll");
                break;
        }
        return true;
    }

    private void extractWinComponentFiles() {
        File rootDir = rootFS.getRootDir();
        File windowsDir = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/windows");
        File systemRegFile = new File(rootDir, RootFS.WINEPREFIX+"/system.reg");

        try {
            JSONObject wincomponentsJSONObject = new JSONObject(FileUtils.readString(this, "wincomponents/wincomponents.json"));
            Iterator<String[]> oldWinComponentsIter = new KeyValueSet(container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS)).iterator();
            ArrayList<String> builtinDlls = new ArrayList<>();

            for (String[] wincomponent : new KeyValueSet(wincomponents)) {
                if (wincomponent[1].equals(oldWinComponentsIter.next()[1])) continue;
                String identifier = wincomponent[0];
                boolean useNative = wincomponent[1].equals("1");

                if (useNative) {
                    logExtraction("wincomponents " + identifier, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "wincomponents/"+identifier+".tzst", windowsDir));
                }
                else {
                    JSONObject wincomponentJSONObject = wincomponentsJSONObject.getJSONObject(identifier);
                    if (wincomponentJSONObject.getBoolean("restoreBuiltinDlls")) {
                        JSONArray dlnames = wincomponentJSONObject.getJSONArray("dlnames");
                        for (int i = 0; i < dlnames.length(); i++) {
                            String dlname = dlnames.getString(i);
                            builtinDlls.add(!dlname.endsWith(".exe") ? dlname+".dll" : dlname);
                        }
                    }
                    else {
                        logExtraction("wincomponents-listener " + identifier, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "wincomponents/"+identifier+".tzst", windowsDir, (destination, size) -> {
                            String name = destination.getName();
                            if (name.endsWith(".dll") || name.endsWith(".manifest") || name.endsWith("_deadbeef")) FileUtils.delete(destination);
                            return null;
                        }));
                    }
                }

                WineUtils.setWinComponentRegistryKeys(systemRegFile, identifier, useNative);
            }

            if (!builtinDlls.isEmpty()) restoreBuiltinDllFiles(builtinDlls.toArray(new String[0]));
            WineUtils.overrideWinComponentDlls(this, container, wincomponents);
        }
        catch (JSONException e) {
            Log.e(LOG_TAG, "[startup] extractWinComponentFiles swallowed JSONException: " + e.getMessage(), e);
        }
    }

    private void restoreBuiltinDllFiles(final String... dlls) {
        File rootDir = rootFS.getRootDir();
        File wineDir = new File(rootDir, rootFS.getWinePath());
        File wineSystem32Dir = new File(wineDir, "/lib/wine/x86_64-windows");
        File wineSysWoW64Dir = new File(wineDir, "/lib/wine/i386-windows");
        File containerSystem32Dir = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/windows/system32");
        File containerSysWoW64Dir = new File(rootDir, RootFS.WINEPREFIX+"/drive_c/windows/syswow64");;

        for (String dll : dlls) {
            FileUtils.copy(new File(wineSysWoW64Dir, dll), new File(containerSysWoW64Dir, dll));
            FileUtils.copy(new File(wineSystem32Dir, dll), new File(containerSystem32Dir, dll));
        }
    }

    private boolean isGenerateWineprefix() {
        return getIntent().getBooleanExtra("generate_wineprefix", false);
    }

    private String getWineStartCommand() {
        String cmdArgs = "";
        String raw = getIntent().getStringExtra("exec_path");
        String path = raw == null ? "" : WineUtils.unixToDOSPath(raw, container);
        if (raw != null && !getIntent().getBooleanExtra(OPEN_GUEST_DOCUMENT, false) && shortcut == null) {
            // Defense in depth for internal raw-path callers, and a recheck before direct dispatch.
            File selected = new File(raw);
            String extension = FileUtils.getExtension(selected.getName()).toLowerCase(java.util.Locale.ROOT);
            GuestLaunchFormat format = GuestLaunchFormat.inspect(selected);
            boolean direct = (format.kind == GuestLaunchFormat.Kind.PE && extension.equals("exe")) ||
                    (format.kind == GuestLaunchFormat.Kind.DOCUMENT && (extension.equals("bat") || extension.equals("cmd")));
            if (!format.blocksOpen(extension) && direct && isGuestOpenPath(path)) {
                String command = "C:\\windows\\winhandler.exe /dir " + StringUtils.escapeDOSPath(FileUtils.getDirname(path))
                        + " \"" + FileUtils.getName(path) + "\"";
                if (overrideEnvVars != null && overrideEnvVars.has("EXTRA_EXEC_ARGS")) {
                    command += " " + overrideEnvVars.get("EXTRA_EXEC_ARGS");
                    overrideEnvVars.remove("EXTRA_EXEC_ARGS");
                }
                return command;
            }
        }
        if (raw != null || getIntent().getBooleanExtra(OPEN_GUEST_DOCUMENT, false)) {
            if (WineFileExplorer.MANAGED_NAME.equals(guestFileManager) && isGuestOpenPath(path)) {
                return "C:\\windows\\winhandler.exe /dir C:\\windows \"" + guestFileManager
                        + "\" --show-and-open \"" + path + "\"";
            }
            sessionUi.post(() -> AppUtils.showToast(this, R.string.file_manager_document_open_failed));
            return "C:\\windows\\winhandler.exe /dir C:\\windows \"" + guestFileManager + "\"";
        }
        String execPath = null;
        String execArgs = "";

        if (shortcut != null) {
            execArgs = shortcut.getExtra("execArgs");
            execArgs = !execArgs.isEmpty() ? " "+execArgs : "";

            if (shortcut.isLinkPath()) {
                cmdArgs = "\""+shortcut.path+"\""+execArgs;
            }
            else execPath = shortcut.path;
        }

        if (execPath != null) {
            String execDir = FileUtils.getDirname(execPath);
            String filename = FileUtils.getName(execPath);
            int dotIndex, spaceIndex;
            if ((dotIndex = filename.lastIndexOf(".")) != -1 && (spaceIndex = filename.indexOf(" ", dotIndex)) != -1) {
                execArgs = filename.substring(spaceIndex+1)+execArgs;
                filename = filename.substring(0, spaceIndex);
            }
            cmdArgs = "/dir "+StringUtils.escapeDOSPath(execDir)+" \""+filename+"\""+execArgs;
        }

        if (cmdArgs.isEmpty()) cmdArgs = "/dir C:\\windows \"" + guestFileManager + "\"";

        if (overrideEnvVars != null && overrideEnvVars.has("EXTRA_EXEC_ARGS")) {
            cmdArgs += " "+overrideEnvVars.get("EXTRA_EXEC_ARGS");
            overrideEnvVars.remove("EXTRA_EXEC_ARGS");
        }
        return "C:\\windows\\winhandler.exe "+cmdArgs;
    }

    private static boolean isGuestOpenPath(String path) {
        return path.length() >= 4 && path.charAt(1) == ':' && path.indexOf('"') < 0
                && path.chars().noneMatch(c -> c < 32);
    }

    public XServer getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public XServerView getXServerView() {
        return xServerView;
    }

    public Container getContainer() {
        return container;
    }

    public RootFS getRootFs() {
        return rootFS;
    }

    public EnvVars getOverrideEnvVars() {
        if (overrideEnvVars == null) overrideEnvVars = new EnvVars();
        return overrideEnvVars;
    }

    public String getDXWrapper() {
        return dxwrapper;
    }

    public void setDXWrapper(String dxwrapper) {
        this.dxwrapper = dxwrapper;
    }

    public ScreenInfo getScreenInfo() {
        return screenInfo;
    }

    public void setScreenInfo(ScreenInfo screenInfo) {
        this.screenInfo = screenInfo;
    }

    private ScreenInfo resolveScreenInfo(String value) {
        if (!value.equals("native")) return new ScreenInfo(value);

        int width = AppUtils.getScreenWidth();
        int height = AppUtils.getScreenHeight();
        return new ScreenInfo(width - (width % 2), height - (height % 2));
    }

    public String getWinComponents() {
        return wincomponents;
    }

    public void setWinComponents(String wincomponents) {
        this.wincomponents = wincomponents;
    }

    public DebugDialog getDebugDialog() {
        return debugDialog;
    }

    public String getScreenEffectProfile() {
        return screenEffectProfile;
    }

    public void setScreenEffectProfile(String screenEffectProfile) {
        this.screenEffectProfile = screenEffectProfile;
    }

    private void changeWineAudioDriver() {
        if (!audioDriver.equals(container.getExtra("audioDriver"))) {
            Log.d(LOG_TAG, "[startup] changeWineAudioDriver: " + audioDriver);
            File rootDir = rootFS.getRootDir();
            File userRegFile = new File(rootDir, RootFS.WINEPREFIX+"/user.reg");
            try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
                if (audioDriver.equals(AudioDrivers.ALSA)) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "alsa");
                }
                else if (audioDriver.equals(AudioDrivers.PULSEAUDIO)) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse");
                }
            }
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }

    private void applyGeneralPatches(Container container) {
        File rootDir = rootFS.getRootDir();
        FileUtils.delete(new File(rootDir, "/opt/apps"));
        logExtraction("rootfs_patches.tzst", TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "rootfs_patches.tzst", rootDir));
        logExtraction("pulseaudio.tzst", TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "pulseaudio.tzst", new File(getFilesDir(), "pulseaudio")));
        WineUtils.applySystemTweaks(this, wineInfo);
        container.putExtra("dxwrapper", null);
        container.putExtra("desktopTheme", null);
        SettingsFragment.invalidateAppliedComponentVersions(this);
    }

    public void changeFrameRatingVisibility(Window window, boolean visible) {
        if (frameRating == null) return;
        if (visible) {
            if (window.id == frameRatingWindowId) return;
            Window child = window.getChildAt(0);
            boolean viewable = window.attributes.isMapped() && window.getWidth() >= ScreenInfo.MIN_WIDTH && window.getHeight() >= ScreenInfo.MIN_HEIGHT;
            Window frameRatingWindow = null;
            if (viewable && (window.isSurface() || (child != null && child.isSurface()))) {
                frameRatingWindow = window.isSurface() ? window : child;
            }
            else if (window.isSurface() && !window.isApplicationWindow()) {
                Window parent = window.getParent();
                if (parent != null && parent.isApplicationWindow() && !parent.isSurface()) frameRatingWindow = window;
            }

            if (frameRatingWindow != null) {
                if (frameRating.getMode() == FrameRating.Mode.FULL) {
                    Property gpuInfo = frameRatingWindow.getProperty(Atom._NET_WM_GPU_INFO);
                    frameRating.setGPUInfo(gpuInfo != null ? new String(gpuInfo.data.array()) : "N/A");
                }
                frameRatingWindowId = frameRatingWindow.id;
                frameRating.reset();
            }
        }
        else if (window.id == frameRatingWindowId) {
            frameRatingWindowId = -1;
            runOnUiThread(() -> {
                if (session.isClosing() || frameRatingWindowId != -1) return;
                frameRating.removeCallbacks(frameRating);
                frameRating.setVisibility(View.GONE);
            });
        }
    }

    public boolean verifyUserRegistry() {
        File userRegFile = new File(rootFS.getRootDir(), RootFS.WINEPREFIX+"/user.reg");
        String lastModified = String.valueOf(userRegFile.lastModified());

        if (!lastModified.equals(container.getExtra("userRegLastModified"))) {
            try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
                registryEditor.removeKey("Software\\Wow6432Node\\Wine", true);
            }

            container.putExtra("userRegLastModified", lastModified);
            return true;
        }
        else return false;
    }
}
