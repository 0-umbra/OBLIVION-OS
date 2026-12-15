package com.oblivion.os.xenvironment;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.EnvVars;
import com.oblivion.os.core.FileUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Relocates upstream absolute RootFS paths in installed runtime files without touching container
 * data. Winlator's RootFS, Wine and Box64 builds contain the exact filesystem prefix below in ELF
 * strings and configuration files. An environment variable cannot override Wine's server socket
 * path because that path is compiled directly into wineserver and ntdll.
 */
public final class RootFSPathRelocator {
    static final String LEGACY_ROOT_PATH = "/data/data/com.winlator/files/rootfs";
    private static final byte[] LEGACY_ROOT_BYTES = LEGACY_ROOT_PATH.getBytes(StandardCharsets.UTF_8);
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int RELOCATION_VERSION = 1;
    private static final String MARKER_NAME = ".oblivion-path-relocation-v" + RELOCATION_VERSION;

    private RootFSPathRelocator() {}

    public static final class Result {
        public final File alias;
        public final int scannedFiles;
        public final int patchedFiles;
        public final int replacements;
        public final boolean alreadyRelocated;

        private Result(File alias, int scannedFiles, int patchedFiles, int replacements,
                       boolean alreadyRelocated) {
            this.alias = alias;
            this.scannedFiles = scannedFiles;
            this.patchedFiles = patchedFiles;
            this.replacements = replacements;
            this.alreadyRelocated = alreadyRelocated;
        }
    }

    static final class Stats {
        int scannedFiles;
        int patchedFiles;
        int replacements;
        int errors;

        void add(Stats other) {
            scannedFiles += other.scannedFiles;
            patchedFiles += other.patchedFiles;
            replacements += other.replacements;
            errors += other.errors;
        }
    }

    /**
     * Relocates the immutable/system portion of an installed RootFS. The replacement is a
     * dynamically-created app-private symlink to the real RootFS and is deliberately the same
     * UTF-8 length as the legacy prefix. Equal-length replacement keeps ELF string tables,
     * offsets, file sizes and permissions intact.
     */
    public static Result ensureRelocated(Context context, RootFS rootFS) throws IOException {
        File rootDir = rootFS.getRootDir().getAbsoluteFile();
        File filesDir = context.getFilesDir().getAbsoluteFile();
        File dataDir = filesDir.getParentFile();
        if (dataDir == null) throw new IOException("Unable to resolve application data directory");
        File alias;
        try {
            alias = buildAliasPath(dataDir);
        }
        catch (IllegalArgumentException failure) {
            throw new IOException("Unable to build an app-private RootFS alias", failure);
        }
        ensureAlias(alias, rootDir);

        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String signature = RELOCATION_VERSION + "|" + AppUtils.getVersionCode(context)
                + "|" + rootFS.getVersion()
                + "|" + preferences.getString("current_box64_version", "")
                + "|" + preferences.getString("current_graphics_driver", "")
                + "|" + rootFS.getWinePath()
                + "|" + alias.getAbsolutePath();
        File marker = new File(rootFS.getRFSVersionFile().getParentFile(), MARKER_NAME);

        // Component archives can be re-extracted without changing the RootFS version. Recheck the
        // small set of known path-bearing launch files every time, even when the full-tree marker
        // is current. This keeps Box64/Wine/graphics selection changes safe without rescanning the
        // complete RootFS on every container launch.
        Stats stats = relocateCriticalFiles(rootFS, alias.getAbsolutePath());
        boolean markerMatches = signature.equals(readMarker(marker));
        if (markerMatches && !requiredWineFilesContainLegacyPath(rootFS)) {
            if (stats.errors > 0) {
                throw new IOException("Unable to relocate " + stats.errors + " runtime file(s)");
            }
            return new Result(alias, stats.scannedFiles, stats.patchedFiles,
                    stats.replacements, true);
        }

        Set<String> excludedPaths = new HashSet<>();
        excludedPaths.add(new File(rootDir, "home").getAbsolutePath());
        excludedPaths.add(new File(rootDir, "tmp").getAbsolutePath());
        excludedPaths.add(rootFS.getInstalledWineDir().getAbsolutePath());

        stats.add(relocateDirectory(rootDir, alias.getAbsolutePath(), excludedPaths));

        // Installed Wine distributions are user-selected runtime components. Relocate only the
        // active one; do not rewrite inactive distributions or any Wine prefix/container data.
        File activeWineDir = new File(rootDir, rootFS.getWinePath()).getAbsoluteFile();
        if (isInside(activeWineDir, rootFS.getInstalledWineDir())) {
            stats.add(relocateDirectory(activeWineDir, alias.getAbsolutePath(), new HashSet<>()));
        }

        if (requiredWineFilesContainLegacyPath(rootFS)) {
            throw new IOException("Active Wine runtime still contains the legacy application-data path");
        }
        if (stats.errors > 0) {
            throw new IOException("Unable to relocate " + stats.errors + " RootFS runtime file(s)");
        }
        if (!FileUtils.writeString(marker, signature)) {
            throw new IOException("Unable to record RootFS path relocation state");
        }
        return new Result(alias, stats.scannedFiles, stats.patchedFiles, stats.replacements, false);
    }

    /**
     * Rewrites only the exact legacy filesystem prefix in caller-supplied environment values.
     * Environment strings are not layout-constrained, so they use the real current RootFS path
     * rather than the compact alias required by already-compiled binaries.
     */
    public static int relocateEnvironment(EnvVars environment, File rootDir) {
        int replacements = 0;
        String activeRoot = rootDir.getAbsolutePath();
        for (String name : environment) {
            String value = environment.get(name);
            if (!value.contains(LEGACY_ROOT_PATH)) continue;
            environment.put(name, value.replace(LEGACY_ROOT_PATH, activeRoot));
            replacements++;
        }
        return replacements;
    }

    /** Builds a short dynamic alias whose encoded length exactly matches the compiled-in prefix. */
    static File buildAliasPath(File dataDir) {
        String parent = dataDir.getAbsolutePath();
        int parentBytes = parent.getBytes(StandardCharsets.UTF_8).length;
        int nameLength = LEGACY_ROOT_BYTES.length - parentBytes - 1;
        if (nameLength < 2) {
            throw new IllegalArgumentException("Application data path is too long for RootFS relocation");
        }
        StringBuilder name = new StringBuilder(nameLength).append('.').append('r');
        while (name.length() < nameLength) name.append('f');
        File alias = new File(dataDir, name.toString()).getAbsoluteFile();
        if (alias.getAbsolutePath().getBytes(StandardCharsets.UTF_8).length != LEGACY_ROOT_BYTES.length) {
            throw new IllegalArgumentException("Unable to construct an equal-length RootFS alias");
        }
        return alias;
    }

    private static void ensureAlias(File alias, File rootDir) throws IOException {
        if (FileUtils.isSymlink(alias)) {
            String target = FileUtils.readSymlink(alias);
            File resolvedTarget = new File(target);
            if (!resolvedTarget.isAbsolute()) resolvedTarget = new File(alias.getParentFile(), target);
            if (resolvedTarget.getCanonicalFile().equals(rootDir.getCanonicalFile())) return;
            if (!alias.delete()) throw new IOException("Unable to replace stale RootFS alias");
        }
        else if (alias.exists()) {
            throw new IOException("RootFS alias path is occupied by a non-symlink file");
        }

        File parent = alias.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IOException("Unable to prepare RootFS alias directory");
        }
        FileUtils.symlink(rootDir, alias);
        if (!FileUtils.isSymlink(alias)) throw new IOException("Unable to create RootFS alias");
        String target = FileUtils.readSymlink(alias);
        File resolvedTarget = new File(target);
        if (!resolvedTarget.isAbsolute()) resolvedTarget = new File(parent, target);
        if (!resolvedTarget.getCanonicalFile().equals(rootDir.getCanonicalFile())) {
            throw new IOException("RootFS alias does not resolve to the active RootFS");
        }
    }

    static Stats relocateDirectory(File directory, String replacementRoot,
                                   Set<String> excludedPaths) {
        Stats stats = new Stats();
        if (directory == null || !directory.exists() || FileUtils.isSymlink(directory)) return stats;
        String absolutePath = directory.getAbsolutePath();
        if (excludedPaths.contains(absolutePath)) return stats;

        if (directory.isDirectory()) {
            File[] children = directory.listFiles();
            if (children == null) {
                stats.errors++;
                return stats;
            }
            for (File child : children) {
                stats.add(relocateDirectory(child, replacementRoot, excludedPaths));
            }
            return stats;
        }

        stats.scannedFiles++;
        try {
            int replacements = relocateFile(directory, replacementRoot);
            if (replacements > 0) {
                stats.patchedFiles++;
                stats.replacements += replacements;
            }
        }
        catch (IOException e) {
            stats.errors++;
        }
        return stats;
    }

    static int relocateFile(File file, String replacementRoot) throws IOException {
        byte[] replacement = replacementRoot.getBytes(StandardCharsets.UTF_8);
        if (replacement.length != LEGACY_ROOT_BYTES.length) {
            throw new IllegalArgumentException("RootFS replacement path must preserve byte length");
        }

        List<Long> offsets = findOffsets(file, LEGACY_ROOT_BYTES);
        if (offsets.isEmpty()) return 0;
        try (RandomAccessFile output = new RandomAccessFile(file, "rw")) {
            for (long offset : offsets) {
                output.seek(offset);
                output.write(replacement);
            }
        }
        return offsets.size();
    }

    static boolean containsLegacyPath(File file) throws IOException {
        return !findOffsets(file, LEGACY_ROOT_BYTES).isEmpty();
    }

    private static List<Long> findOffsets(File file, byte[] pattern) throws IOException {
        ArrayList<Long> offsets = new ArrayList<>();
        if (!file.isFile() || FileUtils.isSymlink(file)) return offsets;

        byte[] buffer = new byte[BUFFER_SIZE + pattern.length - 1];
        int carry = 0;
        long bytesRead = 0;
        try (BufferedInputStream input = new BufferedInputStream(
                new FileInputStream(file), BUFFER_SIZE)) {
            while (true) {
                int count = input.read(buffer, carry, BUFFER_SIZE);
                if (count == -1) break;
                if (count == 0) continue;
                int total = carry + count;
                int searchLimit = total - pattern.length + 1;
                long bufferOffset = bytesRead - carry;
                for (int index = 0; index < searchLimit; index++) {
                    if (matches(buffer, index, pattern)) {
                        offsets.add(bufferOffset + index);
                        index += pattern.length - 1;
                    }
                }
                carry = Math.min(pattern.length - 1, total);
                System.arraycopy(buffer, total - carry, buffer, 0, carry);
                bytesRead += count;
            }
        }
        return offsets;
    }

    private static boolean matches(byte[] data, int offset, byte[] pattern) {
        for (int index = 0; index < pattern.length; index++) {
            if (data[offset + index] != pattern[index]) return false;
        }
        return true;
    }

    private static Stats relocateCriticalFiles(RootFS rootFS, String replacementRoot) {
        File rootDir = rootFS.getRootDir();
        File wineDir = new File(rootDir, rootFS.getWinePath());
        String[] paths = {
                new File(rootDir, "usr/local/bin/box64").getPath(),
                new File(rootDir, "usr/lib/libGL.so.1.7.0").getPath(),
                new File(rootDir, "usr/lib/libvulkan_vortek.so").getPath(),
                new File(rootDir, "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json").getPath(),
                new File(rootDir, "usr/share/vulkan/icd.d/vortek_icd.aarch64.json").getPath(),
                new File(rootDir, "usr/lib/alsa-lib/libasound_module_pcm_android_aserver.so").getPath(),
                new File(wineDir, "bin/wineserver").getPath(),
                new File(wineDir, "lib/wine/x86_64-unix/ntdll.so").getPath(),
                new File(wineDir, "lib/wine/x86_64-unix/nsiproxy.so").getPath(),
                new File(wineDir, "lib64/wine/x86_64-unix/ntdll.so").getPath(),
                new File(wineDir, "lib64/wine/x86_64-unix/nsiproxy.so").getPath(),
                new File(wineDir, "lib/wine/i386-unix/ntdll.so").getPath(),
                new File(wineDir, "lib/wine/i386-unix/nsiproxy.so").getPath(),
                new File(wineDir, "lib64/wine/i386-unix/ntdll.so").getPath(),
                new File(wineDir, "lib64/wine/i386-unix/nsiproxy.so").getPath()
        };
        Stats stats = new Stats();
        for (String path : paths) {
            File file = new File(path);
            if (!file.isFile() || FileUtils.isSymlink(file)) continue;
            stats.scannedFiles++;
            try {
                int replacements = relocateFile(file, replacementRoot);
                if (replacements > 0) {
                    stats.patchedFiles++;
                    stats.replacements += replacements;
                }
            }
            catch (IOException e) {
                stats.errors++;
            }
        }
        return stats;
    }

    private static boolean requiredWineFilesContainLegacyPath(RootFS rootFS) throws IOException {
        File wineDir = new File(rootFS.getRootDir(), rootFS.getWinePath());
        String[] requiredRelativePaths = {
                "bin/wineserver",
                "lib/wine/x86_64-unix/ntdll.so",
                "lib64/wine/x86_64-unix/ntdll.so",
                "lib/wine/i386-unix/ntdll.so",
                "lib64/wine/i386-unix/ntdll.so"
        };
        for (String relativePath : requiredRelativePaths) {
            File file = new File(wineDir, relativePath);
            if (file.isFile() && containsLegacyPath(file)) return true;
        }
        return false;
    }

    private static boolean isInside(File file, File directory) {
        try {
            String filePath = file.getCanonicalPath();
            String directoryPath = directory.getCanonicalPath();
            return filePath.equals(directoryPath)
                    || filePath.startsWith(directoryPath + File.separator);
        }
        catch (IOException e) {
            return false;
        }
    }

    private static String readMarker(File marker) {
        if (!marker.isFile()) return "";
        try {
            return new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            return "";
        }
    }
}
