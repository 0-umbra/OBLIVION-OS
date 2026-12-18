package com.oblivion.os.core;

import android.content.Context;
import android.net.Uri;

import com.oblivion.os.MainActivity;
import com.oblivion.os.box64.Box64Preset;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.xenvironment.RootFS;
import com.oblivion.os.xenvironment.XEnvironment;
import com.oblivion.os.xenvironment.components.GuestProgramLauncherComponent;

import java.io.File;
import java.util.ArrayList;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public abstract class WineInstaller {
    private static File getStage(RootFS rootFS, File wineDir) throws IOException {
        File staging = new File(rootFS.getInstalledWineDir(), "preinstall").getCanonicalFile();
        File path = wineDir.getCanonicalFile();
        while (path != null && !staging.equals(path.getParentFile())) path = path.getParentFile();
        if (path == null || !path.getName().startsWith("wine-install-")) {
            throw new IOException("Wine installation is not in the staging directory");
        }
        return path;
    }

    public static void generateWineprefix(WineInfo wineInfo, XEnvironment environment, EnvVars envVars) throws IOException {
        RootFS rootFS = environment.getRootFS();
        File staging = getStage(rootFS, new File(wineInfo.path));
        File home = new File(staging, "container-pattern");
        if (!home.mkdir()) throw new IOException("Could not create the installer home");
        rootFS.setWinePath(wineInfo.path);
        envVars.put("HOME", home.getPath());
        envVars.put("WINEPREFIX", new File(home, ".wine").getPath());
        envVars.put("WINEDLLOVERRIDES", "mscoree,mshtml=d");
        GuestProgramLauncherComponent launcher = environment.getComponent(GuestProgramLauncherComponent.class);
        launcher.setBox64Preset(Box64Preset.STABILITY);
        // winecfg in a virtual desktop can leave the independent Explorer loop running.
        // A finite wineboot command gives prefix generation its own completion signal.
        launcher.setGuestExecutable("wine wineboot -i");
    }

    /** Called only after the installer prefix has stopped. Never follows the container home link. */
    public static boolean finishWineprefixInstall(WineInfo wineInfo, RootFS rootFS) {
        try {
            File wineDir = new File(wineInfo.path);
            File staging = getStage(rootFS, wineDir);
            File prefix = new File(staging, "container-pattern/.wine");
            if (!new File(prefix, "system.reg").isFile() || !new File(prefix, "user.reg").isFile()
                    || !WineUtils.markWineprefixUpdated(prefix)) return false;
            File[] userFiles = new File(prefix, "drive_c/users/xuser").listFiles();
            if (userFiles != null) {
                for (File userFile : userFiles) {
                    if (FileUtils.isSymlink(userFile) && (!userFile.delete() || !userFile.mkdir())) return false;
                }
            }
            File pattern = new File(staging, "container-pattern-"+wineInfo.fullVersion()+".tzst");
            File installedDir = rootFS.getInstalledWineDir();
            File installedWine = new File(installedDir, wineInfo.identifier());
            File installedPattern = new File(installedDir, pattern.getName());
            if (installedWine.exists() || installedPattern.exists()) return false;
            if (!TarCompressorUtils.compress(TarCompressorUtils.Type.ZSTD, prefix, pattern,
                    MainActivity.CONTAINER_PATTERN_COMPRESSION_LEVEL) || !pattern.renameTo(installedPattern)) return false;
            if (wineDir.renameTo(installedWine)) return true;
            installedPattern.delete();
        }
        catch (IOException e) { return false; }
        return false;
    }

    public static void discardStaging(RootFS rootFS, WineInfo wineInfo) {
        if (wineInfo == null || wineInfo.path == null) return;
        try { FileUtils.delete(getStage(rootFS, new File(wineInfo.path))); }
        catch (IOException ignored) { /* Never delete an installed Wine directory. */ }
    }

    public static void prepareWineInstallAsync(Context context, Uri uri, Callback<WineInfo> callback) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            File job = null;
            WineInfo info = null;
            try {
                File staging = new File(RootFS.find(app).getInstalledWineDir(), "preinstall");
                if (!staging.isDirectory() && !staging.mkdirs() && !staging.isDirectory()) {
                    throw new IOException("Could not create installer staging directory");
                }
                job = Files.createTempDirectory(staging.toPath(), "wine-install-").toFile();
                File destination = new File(job, "wine");
                if (destination.mkdir() && TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, app, uri, destination)) {
                    info = findWineVersion(app, destination);
                }
            }
            catch (RuntimeException | IOException | LinkageError e) {
                DiagnosticLog.exception(app, "WINE CHECK", "Wine installer preparation failed", e);
            }
            finally {
                if (info == null && job != null) FileUtils.delete(job);
            }
            callback.call(info);
        }, "wine-installer-prepare").start();
    }

    private static WineInfo findWineVersion(Context context, File wineDir) throws IOException {
        if (wineDir == null || !wineDir.isDirectory()) {
            return null;
        }
        File[] files = wineDir.listFiles();
        if (files == null || files.length == 0) {
            return null;
        }

        if (files.length == 1) {
            if (!files[0].isDirectory()) {
                return null;
            }
            wineDir = files[0];
            files = wineDir.listFiles();
            if (files == null || files.length == 0) {
                return null;
            }
        }

        File binDir = null;
        for (File file : files) {
            if (file.isDirectory() && file.getName().equals("bin")) {
                binDir = file;
                break;
            }
        }

        if (binDir == null) {
            return null;
        }

        File wineBin = new File(binDir, "wine");
        File wineBin64 = new File(binDir, "wine64");

        if (!wineBin.isFile()) {
            return null;
        }

        final boolean is64Bit = (wineBin64.isFile() && ElfHelper.is64Bit(wineBin64)) || ElfHelper.is64Bit(wineBin);
        if (!is64Bit) {
            return null;
        }

        RootFS rootFS = RootFS.find(context);
        rootFS.setWinePath(wineDir.getPath());
        File wineExecutable = wineBin64.isFile() && ElfHelper.is64Bit(wineBin64) ? wineBin64 : wineBin;
        final String winePath = wineDir.getPath();
        final AtomicReference<WineInfo> result = new AtomicReference<>();
        CountDownLatch versionFound = new CountDownLatch(1);
        Pattern versionPattern = Pattern.compile("^wine-([0-9.]+)-?([0-9.]+)?", Pattern.CASE_INSENSITIVE);
        Callback<String> output = line -> {
            int colon = line.indexOf(": "); // ProcessHelper tags stdout and stderr.
            if (colon < 0) return;
            Matcher matcher = versionPattern.matcher(line.substring(colon + 2));
            if (matcher.find()) {
                result.compareAndSet(null, new WineInfo(matcher.group(1), matcher.group(2), winePath));
                versionFound.countDown();
            }
        };

        GuestRuntimeLease lease = GuestRuntimeLease.tryAcquire();
        if (lease == null) {
            DiagnosticLog.event(context, "WINE CHECK", "Version probe deferred: a container owns the runtime");
            return null;
        }
        try (GuestRuntimeLease ignored = lease) {
            EnvVars envVars = new EnvVars();
            File probeHome = new File(getStage(rootFS, wineDir), "version-probe");
            if (!probeHome.mkdir()) return null;
            envVars.put("HOME", probeHome.getPath());
            envVars.put("WINEPREFIX", new File(probeHome, ".wine").getPath());
            envVars.put("TMPDIR", probeHome.getPath());
            XEnvironment environment = new XEnvironment(context, rootFS);
            GuestProgramLauncherComponent launcher = new GuestProgramLauncherComponent();
            launcher.setEnvVars(envVars);
            launcher.setGuestExecutable(wineExecutable.getPath().replace(" ", "\\ ")+" --version");
            environment.addComponent(launcher);
            if (!launcher.runVersionProbe(output)) return null;
            // Process exit can be delivered just before the last stdout line is drained.
            return versionFound.await(1, TimeUnit.SECONDS) ? result.get() : null;
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    public static ArrayList<WineInfo> getInstalledWineInfos(Context context) {
        ArrayList<WineInfo> wineInfos = new ArrayList<>();
        wineInfos.add(WineInfo.MAIN_WINE_INFO);
        File installedWineDir = RootFS.find(context).getInstalledWineDir();

        File[] files = installedWineDir.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (name.startsWith("wine")) wineInfos.add(WineInfo.fromIdentifier(context, name));
            }
        }

        return wineInfos;
    }
}
