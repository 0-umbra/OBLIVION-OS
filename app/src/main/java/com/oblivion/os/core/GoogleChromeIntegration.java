package com.oblivion.os.core;

import android.app.Activity;
import android.graphics.Bitmap;

import com.oblivion.os.R;
import com.oblivion.os.box64.Box64Preset;
import com.oblivion.os.container.Container;
import com.oblivion.os.container.Drive;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.win32.MSLink;
import com.oblivion.os.win32.PEParser;
import com.oblivion.os.xenvironment.RootFS;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages optional, user-initiated installation and desktop integration of official
 * Google Chrome for Windows inside an OBLIVION OS Wine/Box64 container.
 *
 * Chrome binaries are never bundled or redistributed inside OBLIVION OS due to
 * Google Chrome licensing restrictions.
 */
public final class GoogleChromeIntegration {
    public static final String APP_NAME = "Google Chrome";
    public static final String ICON_NAME = "google-chrome";
    public static final String OFFICIAL_ENTERPRISE_MSI_URL =
            "https://dl.google.com/dl/chrome/install/googlechromestandaloneenterprise64.msi";
    public static final String OFFICIAL_STANDALONE_EXE_URL =
            "https://dl.google.com/chrome/install/ChromeStandaloneSetup64.exe";
    public static final String OFFICIAL_MSI_FILENAME = "googlechromestandaloneenterprise64.msi";
    public static final String INSTALLER_SHORTCUT_FILENAME = "Install Google Chrome.lnk";
    public static final String USER_DATA_DOS_PATH =
            "C:\\users\\" + RootFS.USER + "\\AppData\\Local\\Google\\Chrome\\User Data";
    public static final String FALLBACK_DOWNLOADS_DOS_PATH =
            "C:\\users\\" + RootFS.USER + "\\Downloads";

    private static final String[] CHROME_RELATIVE_PATHS = {
            "Program Files/Google/Chrome/Application/chrome.exe",
            "Program Files (x86)/Google/Chrome/Application/chrome.exe",
            "users/" + RootFS.USER + "/AppData/Local/Google/Chrome/Application/chrome.exe"
    };
    private static final String[] CHROME_DOS_PATHS = {
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\users\\" + RootFS.USER + "\\AppData\\Local\\Google\\Chrome\\Application\\chrome.exe"
    };
    private static final byte[] MSI_OLE_MAGIC = {
            (byte)0xD0, (byte)0xCF, (byte)0x11, (byte)0xE0,
            (byte)0xA1, (byte)0xB1, (byte)0x1A, (byte)0xE1
    };
    private static final byte[] PE_MZ_MAGIC = {'M', 'Z'};
    private static final long MIN_INSTALLER_SIZE_BYTES = 10L * 1024L * 1024L;
    private static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int COPY_BUFFER_SIZE = 32 * 1024;
    private static final int STANDARD_HTTPS_PORT = 443;
    private static final Set<String> ALLOWED_REDIRECT_HOSTS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "dl.google.com",
                    "www.google.com",
                    "edgedl.me.gvt1.com",
                    "redirector.gvt1.com"
            )));
    private static final int[] ICON_BUCKETS = {256, 128, 96, 80, 72, 64, 48};

    public static final class ChromeInstallation {
        public final File hostFile;
        public final String dosPath;

        public ChromeInstallation(File hostFile, String dosPath) {
            this.hostFile = hostFile;
            this.dosPath = dosPath;
        }
    }

    public static final class DownloadsLocation {
        public final File hostDir;
        public final String dosPath;

        public DownloadsLocation(File hostDir, String dosPath) {
            this.hostDir = hostDir;
            this.dosPath = dosPath;
        }
    }

    private GoogleChromeIntegration() {}

    public static boolean isAllowedOfficialDownloadUrl(String rawUrl) {
        return OFFICIAL_ENTERPRISE_MSI_URL.equals(rawUrl)
                || OFFICIAL_STANDALONE_EXE_URL.equals(rawUrl);
    }

    public static boolean isAllowedRedirectUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return false;
        if (rawUrl.indexOf('\r') != -1 || rawUrl.indexOf('\n') != -1 || rawUrl.indexOf('\\') != -1) {
            return false;
        }
        String trimmed = rawUrl.trim();
        try {
            URI uri = URI.create(trimmed);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            if (uri.getUserInfo() != null) return false;

            String rawAuthority = uri.getRawAuthority();
            if (rawAuthority == null || rawAuthority.isEmpty()
                    || rawAuthority.indexOf('@') != -1
                    || rawAuthority.endsWith(":")) {
                return false;
            }

            int port = uri.getPort();
            if (port != -1 && port != STANDARD_HTTPS_PORT) return false;

            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            String lowerHost = host.toLowerCase(Locale.ENGLISH);
            if (!ALLOWED_REDIRECT_HOSTS.contains(lowerHost)) return false;

            String expectedAuthority = port == STANDARD_HTTPS_PORT
                    ? lowerHost + ":" + STANDARD_HTTPS_PORT : lowerHost;
            return expectedAuthority.equals(rawAuthority.toLowerCase(Locale.ENGLISH));
        }
        catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static boolean isValidMsiInstaller(byte[] header, long fileSize) {
        if (fileSize < MIN_INSTALLER_SIZE_BYTES || header == null || header.length < MSI_OLE_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < MSI_OLE_MAGIC.length; i++) {
            if (header[i] != MSI_OLE_MAGIC[i]) return false;
        }
        return true;
    }

    public static boolean isValidPeInstaller(byte[] header, long fileSize) {
        if (fileSize < MIN_INSTALLER_SIZE_BYTES || header == null || header.length < PE_MZ_MAGIC.length) {
            return false;
        }
        return header[0] == PE_MZ_MAGIC[0] && header[1] == PE_MZ_MAGIC[1];
    }

    public static boolean isValidMsiFile(File file) {
        if (file == null || !file.isFile()) return false;
        long size = file.length();
        if (size < MIN_INSTALLER_SIZE_BYTES) return false;
        byte[] header = new byte[MSI_OLE_MAGIC.length];
        try (InputStream in = new FileInputStream(file)) {
            int read = in.read(header);
            return read == MSI_OLE_MAGIC.length && isValidMsiInstaller(header, size);
        }
        catch (IOException e) {
            return false;
        }
    }

    /**
     * Compatibility flags for Chrome under Wine + Box64:
     * - --no-sandbox is required because Wine does not implement Chrome's native NT syscall sandbox (WineHQ Bug #21232).
     * - --disable-gpu* forces software rendering to avoid GPU process hangs on Mali/Wine graphics paths.
     * - --user-data-dir keeps profile, tabs, and bookmarks in persistent container storage.
     */
    public static String buildLaunchArguments(String userDataDirDos) {
        String profileDir = (userDataDirDos != null && !userDataDirDos.trim().isEmpty())
                ? userDataDirDos.trim() : USER_DATA_DOS_PATH;
        return "--no-sandbox --disable-gpu --disable-gpu-compositing --disable-gpu-sandbox"
                + " --disable-crash-reporter --no-first-run --no-default-browser-check"
                + " --user-data-dir=\"" + profileDir + "\"";
    }

    public static String buildWineBrowserCommand(String chromeDosPath, String userDataDirDos) {
        if (chromeDosPath == null || chromeDosPath.trim().isEmpty()) return "";
        return "\"" + chromeDosPath.trim() + "\" " + buildLaunchArguments(userDataDirDos);
    }

    public static String buildDesktopEntry(String desktopLnkDosPath, String iconName) {
        // StringUtils.unescapeDOSPath runs two backslash-strip passes followed by "\\" -> "\".
        String escapedForShortcutParser = desktopLnkDosPath
                .replace("\\", "\\\\\\\\")
                .replace(" ", "\\\\ ");
        return "[Desktop Entry]\n"
                + "Name=" + APP_NAME + "\n"
                + "Exec=env WINEPREFIX=\"/home/" + RootFS.USER + "/.wine\" wine " + escapedForShortcutParser + "\n"
                + "Type=Application\n"
                + "StartupNotify=true\n"
                + "Icon=" + iconName + "\n"
                + "StartupWMClass=chrome.exe\n"
                + "\n[Extra Data]\n"
                + "box64Preset=" + Box64Preset.CONSERVATIVE + "\n";
    }

    public static String buildInitialPreferencesJson(String downloadDirDos) {
        String target = (downloadDirDos != null && !downloadDirDos.trim().isEmpty())
                ? downloadDirDos.trim() : FALLBACK_DOWNLOADS_DOS_PATH;
        return "{\n"
                + "  \"download\": {\n"
                + "    \"default_directory\": \"" + escapeJsonString(target) + "\",\n"
                + "    \"prompt_for_download\": false\n"
                + "  }\n"
                + "}\n";
    }

    public static String escapeJsonString(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '"': out.append("\\\""); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format(Locale.ENGLISH, "\\u%04x", (int)c));
                    }
                    else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }

    public static ChromeInstallation resolveChromeInstallation(File containerRootDir) {
        if (containerRootDir == null) return null;
        File driveC = new File(containerRootDir, ".wine/drive_c");
        for (int i = 0; i < CHROME_RELATIVE_PATHS.length; i++) {
            File candidate = new File(driveC, CHROME_RELATIVE_PATHS[i]);
            if (candidate.isFile()) {
                return new ChromeInstallation(candidate, CHROME_DOS_PATHS[i]);
            }
        }
        return null;
    }

    public static ChromeInstallation findChromeInstallation(Container container) {
        return container != null ? resolveChromeInstallation(container.getRootDir()) : null;
    }

    public static boolean isInstalled(Container container) {
        return findChromeInstallation(container) != null;
    }

    public static String getWineBrowserCommand(Container container) {
        ChromeInstallation installation = findChromeInstallation(container);
        return installation != null ? buildWineBrowserCommand(installation.dosPath, USER_DATA_DOS_PATH) : "";
    }

    public static DownloadsLocation getPreferredDownloadsLocation(Container container) {
        File containerDownloads = new File(container.getUserDir(), "Downloads");
        if (!containerDownloads.isDirectory()) containerDownloads.mkdirs();

        for (Drive drive : container.drivesIterator()) {
            if ("D".equalsIgnoreCase(drive.letter) && drive.path != null && !drive.path.trim().isEmpty()) {
                File dDrive = new File(drive.path);
                if (isDirectoryWritable(dDrive)) {
                    return new DownloadsLocation(dDrive, "D:\\");
                }
            }
        }
        return new DownloadsLocation(containerDownloads, FALLBACK_DOWNLOADS_DOS_PATH);
    }

    private static boolean isDirectoryWritable(File dir) {
        if (dir == null) return false;
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        try {
            File probe = File.createTempFile(".oblivion-write-", ".tmp", dir);
            return probe.delete() || !probe.exists();
        }
        catch (IOException e) {
            return false;
        }
    }

    public static File getDesktopShortcutFile(Container container) {
        return new File(container.getUserDir(), "Desktop/" + APP_NAME + ".lnk");
    }

    public static File getStartMenuShortcutFile(Container container) {
        return new File(container.getStartMenuDir(), "Programs/" + APP_NAME + ".lnk");
    }

    public static File getDesktopEntryFile(Container container) {
        return new File(container.getUserDir(), "Desktop/" + APP_NAME + ".desktop");
    }

    public static File getInstallerFile(Container container) {
        DownloadsLocation downloads = getPreferredDownloadsLocation(container);
        return new File(downloads.hostDir, OFFICIAL_MSI_FILENAME);
    }

    public static boolean hasValidDownloadedInstaller(Container container) {
        File preferred = getInstallerFile(container);
        if (isValidMsiFile(preferred)) return true;
        File fallback = new File(new File(container.getUserDir(), "Downloads"), OFFICIAL_MSI_FILENAME);
        return isValidMsiFile(fallback);
    }

    public static File findDownloadedInstaller(Container container) {
        File preferred = getInstallerFile(container);
        if (isValidMsiFile(preferred)) return preferred;
        File fallback = new File(new File(container.getUserDir(), "Downloads"), OFFICIAL_MSI_FILENAME);
        return isValidMsiFile(fallback) ? fallback : null;
    }

    public static File createInstallerShortcut(Container container, File installerFile) {
        DownloadsLocation fallbackDir = new DownloadsLocation(
                new File(container.getUserDir(), "Downloads"), FALLBACK_DOWNLOADS_DOS_PATH);
        if (!fallbackDir.hostDir.isDirectory()) fallbackDir.hostDir.mkdirs();

        String dosPath = resolveInstallerDosPath(container, installerFile);
        File lnkFile = new File(fallbackDir.hostDir, INSTALLER_SHORTCUT_FILENAME);

        MSLink.LinkInfo linkInfo = new MSLink.LinkInfo();
        linkInfo.targetPath = "C:\\windows\\system32\\msiexec.exe";
        linkInfo.arguments = "/i \"" + dosPath + "\"";
        linkInfo.iconLocation = "C:\\windows\\system32\\msiexec.exe";
        linkInfo.iconIndex = 0;
        linkInfo.showCommand = MSLink.SW_SHOWNORMAL;
        MSLink.createFile(linkInfo, lnkFile);
        return lnkFile;
    }

    private static String resolveInstallerDosPath(Container container, File installerFile) {
        String path = installerFile.getAbsolutePath();
        for (Drive drive : container.drivesIterator()) {
            if (drive.path == null || drive.path.isEmpty()) continue;
            String normalizedDrivePath = StringUtils.removeEndSlash(drive.path);
            if (path.equals(normalizedDrivePath) || path.startsWith(normalizedDrivePath + File.separator)) {
                String rel = path.substring(normalizedDrivePath.length()).replace('/', '\\');
                return drive.letter.toUpperCase(Locale.ENGLISH) + ":" + (rel.startsWith("\\") ? rel : "\\" + rel);
            }
        }
        return FALLBACK_DOWNLOADS_DOS_PATH + "\\" + installerFile.getName();
    }

    /**
     * When Google Chrome is installed inside the container, ensures its Desktop .lnk,
     * Start Menu .lnk, Android Shortcuts .desktop entry, extracted app icon, persistent
     * profile directory, and initial download directory preference are present without
     * overwriting existing user browser data.
     */
    public static boolean syncContainerIntegration(Container container) {
        ChromeInstallation installation = findChromeInstallation(container);
        if (installation == null) return false;

        DownloadsLocation downloads = getPreferredDownloadsLocation(container);
        File userDataDir = new File(container.getUserDir(), "AppData/Local/Google/Chrome/User Data");
        File defaultProfileDir = new File(userDataDir, "Default");
        if (!defaultProfileDir.isDirectory()) defaultProfileDir.mkdirs();

        // Only seed Preferences on first creation so existing user bookmarks/settings are never overwritten.
        File preferencesFile = new File(defaultProfileDir, "Preferences");
        if (!preferencesFile.exists()) {
            FileUtils.writeString(preferencesFile, buildInitialPreferencesJson(downloads.dosPath));
        }

        String args = buildLaunchArguments(USER_DATA_DOS_PATH);
        MSLink.LinkInfo linkInfo = new MSLink.LinkInfo();
        linkInfo.targetPath = installation.dosPath;
        linkInfo.arguments = args;
        linkInfo.iconLocation = installation.dosPath;
        linkInfo.iconIndex = 0;
        linkInfo.showCommand = MSLink.SW_SHOWNORMAL;

        File desktopLnk = getDesktopShortcutFile(container);
        if (desktopLnk.getParentFile() != null && !desktopLnk.getParentFile().isDirectory()) {
            desktopLnk.getParentFile().mkdirs();
        }
        MSLink.createFile(linkInfo, desktopLnk);

        File startMenuLnk = getStartMenuShortcutFile(container);
        if (startMenuLnk.getParentFile() != null && !startMenuLnk.getParentFile().isDirectory()) {
            startMenuLnk.getParentFile().mkdirs();
        }
        MSLink.createFile(linkInfo, startMenuLnk);

        extractChromeIconIfMissing(container, installation.hostFile);

        String desktopLnkDos = "C:\\users\\" + RootFS.USER + "\\Desktop\\" + APP_NAME + ".lnk";
        File desktopEntryFile = getDesktopEntryFile(container);
        FileUtils.writeString(desktopEntryFile, buildDesktopEntry(desktopLnkDos, ICON_NAME));
        return true;
    }

    private static void extractChromeIconIfMissing(Container container, File chromeExe) {
        for (int size : ICON_BUCKETS) {
            if (new File(container.getIconsDir(size), ICON_NAME + ".png").isFile()) {
                return;
            }
        }
        try {
            Bitmap icon = PEParser.extractIcon(chromeExe);
            if (icon == null) return;
            int bucket = selectIconBucket(icon.getWidth());
            File iconsDir = container.getIconsDir(bucket);
            if (!iconsDir.isDirectory()) iconsDir.mkdirs();
            File output = new File(iconsDir, ICON_NAME + ".png");
            ImageUtils.save(icon, output, Bitmap.CompressFormat.PNG, 100);
            icon.recycle();
        }
        catch (Throwable ignored) {}
    }

    private static int selectIconBucket(int width) {
        for (int bucket : ICON_BUCKETS) {
            if (width >= bucket) return bucket;
        }
        return ICON_BUCKETS[ICON_BUCKETS.length - 1];
    }

    public static void downloadOfficialInstaller(
            final Activity activity,
            final Container container,
            final Callback<File> callback) {
        if (!isAllowedOfficialDownloadUrl(OFFICIAL_ENTERPRISE_MSI_URL)) {
            callback.call(null);
            return;
        }

        final File destination = getInstallerFile(container);
        final File tempFile = new File(destination.getParentFile(), destination.getName() + ".part");
        final DownloadProgressDialog dialog = new DownloadProgressDialog(activity);
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        dialog.show(R.string.downloading_google_chrome, () -> cancelled.set(true));

        DiagnosticLog.event(activity, "CHROME", "Starting official Chrome MSI download from dl.google.com");

        Executors.newSingleThreadExecutor().execute(() -> {
            File result = null;
            HttpURLConnection connection = null;
            try {
                if (tempFile.getParentFile() != null && !tempFile.getParentFile().isDirectory()) {
                    tempFile.getParentFile().mkdirs();
                }

                String currentUrl = OFFICIAL_ENTERPRISE_MSI_URL;
                int responseCode = -1;
                for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                    if (!isAllowedRedirectUrl(currentUrl)) {
                        throw new IOException("Disallowed download host");
                    }
                    connection = (HttpURLConnection)new URL(currentUrl).openConnection();
                    connection.setInstanceFollowRedirects(false);
                    connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    connection.setReadTimeout(READ_TIMEOUT_MS);
                    connection.setRequestProperty("User-Agent", "OBLIVION-OS");
                    responseCode = connection.getResponseCode();

                    if (responseCode == HttpURLConnection.HTTP_MOVED_PERM
                            || responseCode == HttpURLConnection.HTTP_MOVED_TEMP
                            || responseCode == HttpURLConnection.HTTP_SEE_OTHER
                            || responseCode == 307
                            || responseCode == 308) {
                        String location = connection.getHeaderField("Location");
                        connection.disconnect();
                        connection = null;
                        if (location == null || location.isEmpty()
                                || location.indexOf('\r') != -1 || location.indexOf('\n') != -1) {
                            throw new IOException("Invalid redirect Location header");
                        }
                        currentUrl = new URL(new URL(currentUrl), location).toString();
                        continue;
                    }
                    break;
                }

                if (connection == null || responseCode != HttpURLConnection.HTTP_OK) {
                    throw new IOException("Unexpected HTTP response: " + responseCode);
                }
                if (!isAllowedRedirectUrl(connection.getURL().toString())) {
                    throw new IOException("Disallowed final download URL");
                }

                long contentLength = connection.getContentLengthLong();
                byte[] header = new byte[MSI_OLE_MAGIC.length];
                int headerFilled = 0;
                long totalBytes = 0;
                int lastProgress = -1;

                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[COPY_BUFFER_SIZE];
                    int read;
                    while ((read = in.read(buffer)) != -1 && !cancelled.get()) {
                        if (headerFilled < header.length) {
                            int toCopy = Math.min(read, header.length - headerFilled);
                            System.arraycopy(buffer, 0, header, headerFilled, toCopy);
                            headerFilled += toCopy;
                        }
                        out.write(buffer, 0, read);
                        totalBytes += read;
                        if (contentLength > 0) {
                            int progress = (int)Math.min(100L, (totalBytes * 100L) / contentLength);
                            if (progress != lastProgress) {
                                lastProgress = progress;
                                final int uiProgress = progress;
                                activity.runOnUiThread(() -> {
                                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                                        dialog.setProgress(uiProgress);
                                    }
                                });
                            }
                        }
                    }
                }

                if (cancelled.get()) {
                    DiagnosticLog.event(activity, "CHROME", "Chrome MSI download cancelled by user");
                }
                else if (headerFilled != header.length || !isValidMsiInstaller(header, totalBytes)) {
                    DiagnosticLog.event(activity, "CHROME",
                            "Chrome MSI validation failed: size=" + totalBytes + ", header=" + Arrays.toString(header));
                }
                else {
                    if (destination.isFile()) destination.delete();
                    if (tempFile.renameTo(destination)) {
                        result = destination;
                        DiagnosticLog.event(activity, "CHROME", "Downloaded and verified Chrome MSI: bytes=" + totalBytes);
                    }
                }
            }
            catch (Exception e) {
                DiagnosticLog.exception(activity, "CHROME", "Chrome MSI download failed", e);
            }
            finally {
                if (connection != null) connection.disconnect();
                if (result == null && tempFile.isFile()) tempFile.delete();
            }

            final File finalResult = result;
            activity.runOnUiThread(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    dialog.close();
                    callback.call(finalResult);
                }
            });
        });
    }
}
