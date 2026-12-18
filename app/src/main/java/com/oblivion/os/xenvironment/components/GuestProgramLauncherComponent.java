package com.oblivion.os.xenvironment.components;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.oblivion.os.box64.Box64Preset;
import com.oblivion.os.box64.Box64PresetManager;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.DefaultVersion;
import com.oblivion.os.core.ElfHelper;
import com.oblivion.os.core.EnvVars;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.GeneralComponents;
import com.oblivion.os.core.LocaleHelper;
import com.oblivion.os.core.ProcessHelper;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.widget.LogView;
import com.oblivion.os.xconnector.UnixSocketConfig;
import com.oblivion.os.xenvironment.EnvironmentComponent;
import com.oblivion.os.xenvironment.RootFS;
import com.oblivion.os.xenvironment.RootFSPathRelocator;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class GuestProgramLauncherComponent extends EnvironmentComponent {
    private String guestExecutable;
    private java.lang.Process process;
    private java.lang.Process sessionWaiter;
    private static GuestProgramLauncherComponent activeOwner;
    private LaunchContext launchContext;

    private static final class LaunchContext {
        final String prefix;
        final EnvVars environment;
        final File root;

        LaunchContext(String prefix, EnvVars environment, File root) {
            this.prefix = prefix;
            this.environment = environment;
            this.root = root;
        }

        java.lang.Process exec(String command, Callback<String> output) throws IOException {
            return ProcessHelper.startProcess(prefix + command, environment, root, output, "LD_LIBRARY_PATH");
        }
    }
    private EnvVars envVars;
    private String box64Preset = Box64Preset.CONSERVATIVE;
    private Callback<Integer> terminationCallback;
    private static final Object lock = new Object();

    @Override
    public void start() {
        synchronized (lock) {
            if (activeOwner != null) throw new IllegalStateException("A Wine launch is already active");
            Log.d("OBLIVION-Startup", "[startup] GuestProgramLauncher: extracting box64");
            DiagnosticLog.event(environment.getContext(), "PROCESS", "Preparing Box64 guest launcher");
            extractBox64File();
            relocateRootFSRuntimePaths();
            copyDefaultBox64RCFile();
            launchContext = prepareLaunch();
            final java.lang.Process launched;
            try {
                launched = launchContext.exec(guestExecutable, limitedOutput());
            }
            catch (IOException e) {
                launchContext = null;
                throw new IllegalStateException("Could not start Box64/Wine", e);
            }
            process = launched;
            activeOwner = this;
            DiagnosticLog.event(environment.getContext(), "PROCESS", "Box64/Wine guest process started");
            ProcessHelper.watchExit(launched, (status) -> {
                final Callback<Integer> callback;
                synchronized (lock) {
                    if (process != launched) return; // A deliberate stop, not a runtime failure.
                    process = null;
                    callback = terminationCallback;
                }
                DiagnosticLog.event(environment.getContext(), "PROCESS", "Guest launcher exited; exitCode=" + status);
                if (callback != null) callback.call(status);
            });
        }
    }

    /** A clean exit of the launcher alone does not prove the Wine prefix has stopped. */
    public void waitForWineSession(Callback<Integer> onExit) throws IOException {
        synchronized (lock) {
            if (launchContext == null || sessionWaiter != null) return;
            if (activeOwner != null && activeOwner != this) throw new IllegalStateException("Another guest owns the runtime");
            java.lang.Process waiter = launchContext.exec("wineserver -w", limitedOutput());
            sessionWaiter = waiter;
            activeOwner = this;
            ProcessHelper.watchExit(waiter, status -> {
                synchronized (lock) {
                    if (sessionWaiter != waiter) return;
                    sessionWaiter = null;
                    // Retain ownership until the Activity shuts the session down.
                }
                onExit.call(status);
            });
        }
    }

    /** End only the prefix captured at launch, before tearing down X/audio. */
    public boolean shutdownWineSession(boolean graceful) {
        final LaunchContext launch;
        synchronized (lock) {
            if (activeOwner != null && activeOwner != this) return false;
            launch = launchContext;
        }
        if (launch == null) return true;
        if (graceful) {
            runShutdownCommand(launch, "wine wineboot -s", 4);
            if (runShutdownCommand(launch, "wineserver -w", 3)) return true;
        }
        runShutdownCommand(launch, "wineserver -k", 2);
        return runShutdownCommand(launch, "wineserver -w", 2);
    }

    private boolean runShutdownCommand(LaunchContext launch, String command, int seconds) {
        java.lang.Process shutdown = null;
        try {
            shutdown = launch.exec(command, limitedOutput());
            if (shutdown.waitFor(seconds, TimeUnit.SECONDS)) {
                DiagnosticLog.event(environment.getContext(), "SESSION", command + "; exitCode=" + shutdown.exitValue());
                return shutdown.exitValue() == 0;
            }
            DiagnosticLog.event(environment.getContext(), "SESSION", command + " timed out");
        }
        catch (IOException | RuntimeException | LinkageError e) {
            DiagnosticLog.exception(environment.getContext(), "SESSION", "Could not run " + command, e);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        finally {
            if (shutdown != null && shutdown.isAlive()) shutdown.destroyForcibly();
        }
        return false;
    }

    /** Runs a bounded --version check under the caller's runtime lease, with no X or shared home. */
    public boolean runVersionProbe(Callback<String> output) throws IOException, InterruptedException {
        synchronized (lock) {
            if (activeOwner != null) return false;
            extractBox64File();
            relocateRootFSRuntimePaths();
            copyDefaultBox64RCFile();
            java.lang.Process probe = prepareLaunch().exec(guestExecutable, output);
            try { return probe.waitFor(15, TimeUnit.SECONDS) && probe.exitValue() == 0; }
            finally { if (probe.isAlive()) probe.destroyForcibly(); }
        }
    }

    @Override
    public void stop() {
        synchronized (lock) {
            if (activeOwner == this) activeOwner = null;
            java.lang.Process launched = process;
            java.lang.Process waiter = sessionWaiter;
            process = null;
            sessionWaiter = null;
            launchContext = null;
            terminationCallback = null;
            if (waiter != null) waiter.destroyForcibly();
            if (launched != null) launched.destroyForcibly();
        }
    }

    public Callback<Integer> getTerminationCallback() {
        return terminationCallback;
    }

    public void setTerminationCallback(Callback<Integer> terminationCallback) {
        this.terminationCallback = terminationCallback;
    }

    public String getGuestExecutable() {
        return guestExecutable;
    }

    public void setGuestExecutable(String guestExecutable) {
        this.guestExecutable = guestExecutable;
    }

    public EnvVars getEnvVars() {
        return envVars;
    }

    public void setEnvVars(EnvVars envVars) {
        this.envVars = envVars;
    }

    public String getBox64Preset() {
        return box64Preset;
    }

    public void setBox64Preset(String box64Preset) {
        this.box64Preset = box64Preset;
    }

    private LaunchContext prepareLaunch() {
        RootFS rootFS = environment.getRootFS();
        File rootDir = rootFS.getRootDir();

        EnvVars envVars = new EnvVars();
        addBox64EnvVars(envVars);
        LocaleHelper.setEnvVars(envVars);

        envVars.put("HOME", rootDir+RootFS.HOME_PATH);
        envVars.put("USER", RootFS.USER);
        envVars.put("TMPDIR", rootDir+"/tmp");
        envVars.put("DISPLAY", ":0");
        envVars.put("PATH", rootDir+rootFS.getWinePath()+"/bin:"+rootDir+"/usr/local/bin:"+rootDir+"/usr/bin");
        envVars.put("BOX64_LD_LIBRARY_PATH", rootDir+"/lib/x86_64-linux-gnu");
        envVars.put("ANDROID_SYSVSHM_SERVER", rootDir+UnixSocketConfig.SYSVSHM_SERVER_PATH);

        if (this.envVars != null) envVars.putAll(this.envVars);
        int relocatedEnvironmentValues = RootFSPathRelocator.relocateEnvironment(envVars, rootDir);
        String guestLibraryPath = envVars.get("LD_LIBRARY_PATH");
        envVars.remove("LD_LIBRARY_PATH");
        envVars.put("BOX64_LD_LIBRARY_PATH", Box64LaunchHelper.mergeGuestLibraryPath(
                envVars.get("BOX64_LD_LIBRARY_PATH"), guestLibraryPath));

        File shmDir = new File(rootDir, "/tmp/shm");
        if (!shmDir.isDirectory()) shmDir.mkdirs();

        File box64File = new File(rootDir, "usr/local/bin/box64");
        if (!box64File.isFile()) {
            throw new RuntimeException("Box64 not found: " + box64File.getPath() + ". Failed to extract box64.");
        }

        // The prebuilt Box64 binary ships with its ELF .interp (and DT_RUNPATH) hardcoded to
        // /data/data/com.winlator. A direct exec therefore fails in com.oblivion.os. The explicit
        // rootfs loader fixes the initial launch, but Box64 also execve()s its recorded argv[0]
        // whenever Wine executes its real loader/preloader. Give Box64 an executable wrapper as
        // argv[0]; the wrapper routes every nested re-exec through this same valid ARM64 loader.
        // Do not expose rootfs LD_LIBRARY_PATH to the wrapper's /system/bin/sh interpreter: Android's
        // linker would try to load the GNU libc linker script. Use ld-linux --library-path instead.
        File loaderFile = new File(rootDir, "usr/lib/ld-linux-aarch64.so.1");
        if (!loaderFile.isFile()) {
            throw new RuntimeException("Dynamic loader not found: " + loaderFile.getPath() + ". Failed to install rootfs.");
        }

        Context context = environment.getContext();
        DiagnosticLog.event(context, "ROOTFS PATHS",
                "Guest environment path relocation complete; relocatedValues="
                        + relocatedEnvironmentValues);
        File arm64LibraryDirectory = rootFS.getLibDir();
        File reexecWrapper = createBox64ReexecWrapper(
                loaderFile, arm64LibraryDirectory, box64File);
        logLaunchDiagnostics(context, rootFS, envVars, box64File, loaderFile,
                arm64LibraryDirectory, reexecWrapper);

        String prefix = Box64LaunchHelper.buildLaunchCommand(
                loaderFile, arm64LibraryDirectory, box64File, reexecWrapper, "");
        int environmentVariableCount = 0;
        for (String ignored : envVars) environmentVariableCount++;
        DiagnosticLog.event(context, "PROCESS",
                "Launching Box64/Wine guest process; command=" + prefix + guestExecutable
                        + "; workingDirectory=rootfs; environmentVariableCount=" + environmentVariableCount);
        return new LaunchContext(prefix, envVars, rootDir);
    }

    private Callback<String> limitedOutput() {
        final int outputLimit = 200;
        AtomicInteger outputLineCount = new AtomicInteger();
        Context context = environment.getContext().getApplicationContext();
        return line -> {
            int lineNumber = outputLineCount.getAndIncrement();
            if (lineNumber < outputLimit) DiagnosticLog.event(context, "PROCESS OUTPUT", line);
            else if (lineNumber == outputLimit) {
                DiagnosticLog.event(context, "PROCESS OUTPUT", "Output capture limit reached; further process output omitted");
            }
        };
    }

    private File createBox64ReexecWrapper(File loaderFile, File arm64LibraryDirectory,
                                          File box64File) {
        File wrapper = new File(environment.getTmpDir(), "box64-reexec");
        String script = Box64LaunchHelper.buildReexecWrapper(
                loaderFile, arm64LibraryDirectory, box64File, wrapper);
        if (!FileUtils.writeString(wrapper, script)) {
            throw new RuntimeException("Unable to create the Box64 re-exec wrapper");
        }
        FileUtils.chmod(wrapper, 0700);
        if (!wrapper.isFile() || !wrapper.canRead() || !wrapper.canExecute()) {
            throw new RuntimeException("Box64 re-exec wrapper is not executable: " + wrapper.getPath());
        }
        return wrapper;
    }

    private void logLaunchDiagnostics(Context context, RootFS rootFS, EnvVars envVars,
                                      File box64File, File loaderFile,
                                      File arm64LibraryDirectory, File reexecWrapper) {
        try {
            File rootDir = rootFS.getRootDir();
            File wineDir = new File(rootDir, rootFS.getWinePath());
            String path = envVars.get("PATH");
            String[] guestArguments = ProcessHelper.splitCommand(guestExecutable);
            String requestedExecutable = guestArguments.length > 0 ? guestArguments[0] : "";
            File resolvedExecutable = Box64LaunchHelper.resolveExecutable(requestedExecutable, path);

            DiagnosticLog.event(context, "WINE CHECK",
                    "Active Wine directory=" + wineDir.getPath()
                            + "; requestedExecutable=" + requestedExecutable
                            + "; resolvedExecutable="
                            + (resolvedExecutable != null ? resolvedExecutable.getPath() : "not found"));
            DiagnosticLog.event(context, "WINE ENV", "PATH=" + path);
            DiagnosticLog.event(context, "WINE ENV", "TMPDIR=" + envVars.get("TMPDIR"));
            DiagnosticLog.event(context, "ANDROID LINKER ENV",
                    "LD_LIBRARY_PATH removed before native process start; ARM64 loader --library-path="
                            + arm64LibraryDirectory.getPath());
            for (String name : envVars) {
                if (name.startsWith("WINE") || name.equals("LD_LIBRARY_PATH")
                        || name.equals("BOX64_LD_LIBRARY_PATH")) {
                    DiagnosticLog.event(context, "WINE ENV", name + "=" + envVars.get(name));
                }
            }

            Map<String, File> checks = new LinkedHashMap<>();
            checks.put("Box64", box64File);
            checks.put("ARM64 loader", loaderFile);
            checks.put("Box64 re-exec wrapper", reexecWrapper);
            if (resolvedExecutable != null) checks.put("resolved Wine executable", resolvedExecutable);
            checks.put("wine", new File(wineDir, "bin/wine"));
            checks.put("wine64", new File(wineDir, "bin/wine64"));
            addWineLoaderChecks(checks, wineDir, "lib");
            addWineLoaderChecks(checks, wineDir, "lib64");

            for (Map.Entry<String, File> check : checks.entrySet()) {
                logFileCheck(context, check.getKey(), check.getValue());
            }
        }
        catch (Throwable failure) {
            // These checks are diagnostic only and must never prevent a launch.
            DiagnosticLog.exception(context, "WINE CHECK", "Unable to complete pre-launch checks", failure);
        }
    }

    private static void addWineLoaderChecks(Map<String, File> checks, File wineDir, String libDir) {
        File unix64Dir = new File(wineDir, libDir + "/wine/x86_64-unix");
        checks.put(libDir + " x86-64 Wine loader", new File(unix64Dir, "wine"));
        checks.put(libDir + " x86-64 Wine preloader", new File(unix64Dir, "wine-preloader"));
        File unix32Dir = new File(wineDir, libDir + "/wine/i386-unix");
        checks.put(libDir + " x86 Wine loader", new File(unix32Dir, "wine"));
        checks.put(libDir + " x86 Wine preloader", new File(unix32Dir, "wine-preloader"));
    }

    private static void logFileCheck(Context context, String label, File file) {
        boolean symlink = FileUtils.isSymlink(file);
        StringBuilder details = new StringBuilder(label)
                .append(": path=").append(file.getPath())
                .append("; exists=").append(file.exists())
                .append("; file=").append(file.isFile())
                .append("; readable=").append(file.canRead())
                .append("; executable=").append(file.canExecute())
                .append("; symlink=").append(symlink);

        File elfFile = file;
        if (symlink) {
            String rawTarget = FileUtils.readSymlink(file);
            File target = new File(rawTarget);
            if (!target.isAbsolute()) target = new File(file.getParentFile(), rawTarget);
            try {
                target = target.getCanonicalFile();
            }
            catch (IOException ignored) {}
            details.append("; symlinkTarget=").append(rawTarget)
                    .append("; resolvedTarget=").append(target.getPath())
                    .append("; targetExists=").append(target.exists());
            elfFile = target;
        }

        ElfHelper.ElfInfo elfInfo = ElfHelper.inspect(elfFile);
        if (elfInfo != null) details.append("; ").append(elfInfo);
        DiagnosticLog.event(context, "EXECUTABLE CHECK", details.toString());
    }

    private void relocateRootFSRuntimePaths() {
        Context context = environment.getContext();
        try {
            RootFSPathRelocator.Result result = RootFSPathRelocator.ensureRelocated(
                    context, environment.getRootFS());
            DiagnosticLog.event(context, "ROOTFS PATHS",
                    "Runtime path relocation ready; reused=" + result.alreadyRelocated
                            + "; scannedFiles=" + result.scannedFiles
                            + "; patchedFiles=" + result.patchedFiles
                            + "; replacements=" + result.replacements
                            + "; activeRoot=" + environment.getRootFS().getRootDir().getPath()
                            + "; appPrivateAlias=" + result.alias.getPath());
        }
        catch (IOException failure) {
            DiagnosticLog.exception(context, "ROOTFS PATHS",
                    "Unable to relocate stale upstream application-data paths", failure);
            throw new RuntimeException("Unable to relocate RootFS runtime paths", failure);
        }
    }

    private void extractBox64File() {
        Context context = environment.getContext();
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String box64Version = preferences.getString("box64_version", DefaultVersion.BOX64);
        String currentBox64Version = preferences.getString("current_box64_version", "");

        if (!box64Version.equals(currentBox64Version)) {
            Log.d("OBLIVION-Startup", "[startup] GuestProgramLauncher: extracting box64 " + box64Version);
            GeneralComponents.extractFile(GeneralComponents.Type.BOX64, context, box64Version, DefaultVersion.BOX64);
            preferences.edit().putString("current_box64_version", box64Version).apply();
        }
    }

    private void copyDefaultBox64RCFile() {
        Context context = environment.getContext();
        RootFS rootFS = environment.getRootFS();
        FileUtils.copy(context, "box64/default.box64rc", new File(rootFS.getRootDir(), "/etc/config.box64rc"));
    }

    private void addBox64EnvVars(EnvVars envVars) {
        Context context = environment.getContext();
        RootFS rootFS = environment.getRootFS();
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        int box64Logs = preferences.getInt("box64_logs", 0);
        boolean saveToFile = preferences.getBoolean("save_logs_to_file", false);

        envVars.put("BOX64_NOBANNER", box64Logs >= 1 ? "0" : "1");
        envVars.put("BOX64_DYNAREC", "1");
        envVars.put("BOX64_DYNACACHE", "0");
        envVars.put("BOX64_DYNAREC_NOHOSTEXT", "lrcpc2");

        if (box64Logs >= 1) {
            envVars.put("BOX64_LOG", "1");
            envVars.put("BOX64_DYNAREC_MISSING", "1");

            if (box64Logs == 2) {
                envVars.put("BOX64_SHOWSEGV", "1");
                envVars.put("BOX64_DLSYM_ERROR", "1");
                envVars.put("BOX64_TRACE_FILE", "stderr");

                if (saveToFile) {
                    File parent = (new File(preferences.getString("log_file", LogView.getLogFile().getPath()))).getParentFile();
                    if (parent != null && parent.isDirectory()) {
                        File traceDir = new File(parent, "trace");
                        if (!traceDir.isDirectory()) traceDir.mkdirs();
                        FileUtils.clear(traceDir);

                        envVars.put("BOX64_TRACE_FILE", traceDir+"/box64-%pid.txt");
                    }
                }
            }
        }

        envVars.putAll(Box64PresetManager.getEnvVars(context, box64Preset));

        File box64RCFile = new File(rootFS.getRootDir(), "/etc/config.box64rc");
        envVars.put("BOX64_RCFILE", box64RCFile.getPath());
    }

}
