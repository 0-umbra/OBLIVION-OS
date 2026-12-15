package com.oblivion.os.xenvironment.components;

import java.io.File;

/** Pure-Java helpers for launching Box64 through its ARM64 loader. */
public final class Box64LaunchHelper {
    private Box64LaunchHelper() {}

    /**
     * Box64 re-executes its recorded argv[0] when an emulated process calls execve(). The packaged
     * Box64 ELF still names the upstream application's interpreter, so argv[0] must be an executable
     * wrapper which routes every re-exec through this installation's ARM64 loader.
     *
     * The wrapper itself is interpreted by Android's /system/bin/sh, so LD_LIBRARY_PATH must be
     * absent from its native process environment before the kernel starts the shell. The ARM64
     * rootfs libraries are supplied directly to ld-linux with --library-path instead.
     */
    public static String buildReexecWrapper(File arm64Loader, File arm64LibraryDirectory,
                                            File box64, File wrapper) {
        String loaderPath = shellQuote(arm64Loader.getAbsolutePath());
        String libraryPath = shellQuote(arm64LibraryDirectory.getAbsolutePath());
        String box64Path = shellQuote(box64.getAbsolutePath());
        String wrapperPath = shellQuote(wrapper.getAbsolutePath());
        return "#!/system/bin/sh\n"
                + "case \"$1\" in\n"
                + "  */lib/wine/*-unix/wine|*/lib/wine/*-unix/wine-preloader|*/lib64/wine/*-unix/wine|*/lib64/wine/*-unix/wine-preloader)\n"
                + "    echo \"OBLIVION Box64 re-exec target: $1\" >&2\n"
                + "    ;;\n"
                + "esac\n"
                + "exec " + loaderPath + " --library-path " + libraryPath
                + " --argv0 " + wrapperPath + " " + box64Path + " \"$@\"\n";
    }

    public static String buildLaunchCommand(File arm64Loader, File arm64LibraryDirectory,
                                            File box64, File wrapper, String guestExecutable) {
        return arm64Loader.getAbsolutePath() + " --library-path "
                + arm64LibraryDirectory.getAbsolutePath() + " --argv0 "
                + wrapper.getAbsolutePath() + " " + box64.getAbsolutePath() + " "
                + guestExecutable;
    }

    /** Combines a caller-provided guest path with Box64's dedicated x86-64 search path. */
    public static String mergeGuestLibraryPath(String box64LibraryPath, String guestLibraryPath) {
        String box64Path = box64LibraryPath == null ? "" : box64LibraryPath.trim();
        String guestPath = guestLibraryPath == null ? "" : guestLibraryPath.trim();
        if (guestPath.isEmpty()) return box64Path;
        if (box64Path.isEmpty()) return guestPath;
        return guestPath + ":" + box64Path;
    }

    /** Resolves an executable exactly as the launch PATH will, without invoking it. */
    public static File resolveExecutable(String executable, String path) {
        if (executable == null || executable.isEmpty()) return null;
        File direct = new File(executable);
        if (direct.isAbsolute() || executable.contains(File.separator)) return direct;
        if (path == null || path.isEmpty()) return null;
        for (String directory : path.split(":")) {
            if (directory.isEmpty()) continue;
            File candidate = new File(directory, executable);
            if (candidate.exists()) return candidate;
        }
        return null;
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
