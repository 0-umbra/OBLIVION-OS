package com.oblivion.os.xenvironment.components;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.oblivion.os.box64.Box64Preset;
import com.oblivion.os.box64.Box64PresetManager;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.DefaultVersion;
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

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class GuestProgramLauncherComponent extends EnvironmentComponent {
    private String guestExecutable;
    private static int pid = -1;
    private EnvVars envVars;
    private String box64Preset = Box64Preset.CONSERVATIVE;
    private Callback<Integer> terminationCallback;
    private static final Object lock = new Object();

    @Override
    public void start() {
        synchronized (lock) {
            stop();
            Log.d("OBLIVION-Startup", "[startup] GuestProgramLauncher: extracting box64");
            DiagnosticLog.event(environment.getContext(), "PROCESS", "Preparing Box64 guest launcher");
            extractBox64File();
            copyDefaultBox64RCFile();
            Log.d("OBLIVION-Startup", "[startup] GuestProgramLauncher: exec guest program");
            pid = execGuestProgram();
            Log.d("OBLIVION-Startup", "[startup] GuestProgramLauncher: guest started, pid=" + pid);
            DiagnosticLog.event(environment.getContext(), "PROCESS", "Box64/Wine guest process started; pid=" + pid);
        }
    }

    @Override
    public void stop() {
        synchronized (lock) {
            if (pid != -1) {
                Process.killProcess(pid);
                pid = -1;
            }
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

    private int execGuestProgram() {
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
        envVars.put("LD_LIBRARY_PATH", rootFS.getLibDir().getPath());
        envVars.put("BOX64_LD_LIBRARY_PATH", rootDir+"/lib/x86_64-linux-gnu");
        envVars.put("ANDROID_SYSVSHM_SERVER", rootDir+UnixSocketConfig.SYSVSHM_SERVER_PATH);

        if (this.envVars != null) envVars.putAll(this.envVars);

        File shmDir = new File(rootDir, "/tmp/shm");
        if (!shmDir.isDirectory()) shmDir.mkdirs();

        File box64File = new File(rootDir, "usr/local/bin/box64");
        if (!box64File.isFile()) {
            throw new RuntimeException("Box64 not found: " + box64File.getPath() + ". Failed to extract box64.");
        }

        // The prebuilt box64 binary ships with its ELF .interp (and DT_RUNPATH)
        // hardcoded to the upstream Winlator data path
        // (/data/data/com.winlator/files/rootfs/lib/ld-linux-aarch64.so.1), which does not
        // exist for com.oblivion.os, so a direct execve of the box64 file fails with
        // ENOENT before any user code runs. Invoke the rootfs dynamic loader explicitly
        // instead — the same convention the kernel uses when following .interp:
        //   argv = [loaderPath, box64Path, ...guestArgs]
        // which delivers to box64 the identical argv (argv[0] = box64Path) that the
        // .interp mechanism would. LD_LIBRARY_PATH (set above to the rootfs lib dir) is
        // honored by the loader before the stale DT_RUNPATH, so libc/libm/libresolv
        // resolve from the rootfs regardless of the stale runpath inside the binary.
        File loaderFile = new File(rootDir, "usr/lib/ld-linux-aarch64.so.1");
        if (!loaderFile.isFile()) {
            throw new RuntimeException("Dynamic loader not found: " + loaderFile.getPath() + ". Failed to install rootfs.");
        }

        String loaderPath = loaderFile.getAbsolutePath();
        String box64Path = box64File.getAbsolutePath();
        String command = loaderPath + " " + box64Path + " " + guestExecutable;
        int environmentVariableCount = 0;
        for (String ignored : envVars) environmentVariableCount++;

        Context context = environment.getContext();
        DiagnosticLog.event(context, "PROCESS",
                "Launching Box64/Wine guest process; command=" + command
                        + "; workingDirectory=rootfs; environmentVariableCount=" + environmentVariableCount);

        final int outputLimit = 200;
        AtomicInteger outputLineCount = new AtomicInteger();
        int guestPid = ProcessHelper.exec(command, envVars, rootDir, (status) -> {
            DiagnosticLog.event(context, "PROCESS", "Box64/Wine guest process exited; exitCode=" + status);
            synchronized (lock) {
                pid = -1;
            }
            if (terminationCallback != null) terminationCallback.call(status);
        }, (line) -> {
            int lineNumber = outputLineCount.getAndIncrement();
            if (lineNumber < outputLimit) {
                DiagnosticLog.event(context, "PROCESS OUTPUT", line);
            }
            else if (lineNumber == outputLimit) {
                DiagnosticLog.event(context, "PROCESS OUTPUT", "Output capture limit reached; further process output omitted");
            }
        });

        if (guestPid == -1) {
            DiagnosticLog.event(context, "PROCESS",
                    "Box64/Wine guest process failed to start; command=" + command
                            + "; workingDirectory=rootfs; environmentVariableCount=" + environmentVariableCount);
            throw new RuntimeException("Guest process failed to start: " + command);
        }

        return guestPid;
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

    @Override
    public void onPause() {
        synchronized (lock) {
            if (pid != -1) {
                List<ProcessHelper.PStat> processes = ProcessHelper.getChildProcesses();
                for (int i = processes.size()-1; i >= 0; i--) {
                    ProcessHelper.PStat process = processes.get(i);
                    if (process.guestProcess && process.state != ProcessHelper.PState.STOPPED) {
                        ProcessHelper.suspendProcess(process.pid);
                    }
                }
            }
        }
    }

    @Override
    public void onResume() {
        synchronized (lock) {
            if (pid != -1) {
                List<ProcessHelper.PStat> processes = ProcessHelper.getChildProcesses();
                for (int i = 0; i < processes.size(); i++) {
                    ProcessHelper.PStat process = processes.get(i);
                    if (process.guestProcess && process.state == ProcessHelper.PState.STOPPED) {
                        ProcessHelper.resumeProcess(process.pid);
                    }
                }
            }
        }
    }
}