package com.oblivion.os.core;

import android.content.Context;

import com.oblivion.os.container.Container;
import com.oblivion.os.core.diagnostics.DiagnosticLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Apply the branding-only overlay to the stock guest executable, not user replacements. */
public final class WineFileExplorer {
    public static final String MANAGED_NAME = "oblivion-wfm.exe";
    public static final String LEGACY_NAME = "wfm.exe";
    private static final String MANAGED_SHA = "3ec28650bab9f368030ba62d761426570b31bc5f4e2b61024bedebf69da17515";
    private static final String PREVIOUS_PREFLIGHT_SHA = "ed4bd84849c40c12b44f7d936f340c4d69450652b3542b0427d8f1cb7d1ef50e";
    private static final String INITIAL_PREFLIGHT_SHA = "7c012b040466a71f8061f8563d105b18c933e614312b89562aa72c90abeb3f2f";
    private static final String FIRST_MANAGED_SHA = "bce8c5b595ce7b4f69fced87bda0b50dda339ac34364831372e4a6c2810cb5be";
    private static final String PREVIOUS_MANAGED_SHA = "96bd48a47b705acabb1c035271767982e688cbd9c3e2d7d8a5f0f08ea144e352";
    private static final int STOCK_SIZE = 308736;
    private static final String STOCK_SHA = "334e8c401e361b57416b108426f355c0d17dd2fde04f0e4af25a0d4667d21eb2";
    private static final String BRANDED_SHA = "43fd0431ba4262f8450fd8801a62eb6011b8cf44234770137b4f10e16803eac2";

    private WineFileExplorer() {}

    public static void installBranding(Context context, Container container) {
        File target = new File(container.getRootDir(), ".wine/drive_c/windows/wfm.exe");
        if (!target.isFile() || target.length() != STOCK_SIZE || Files.isSymbolicLink(target.toPath())) return;
        File staged = null;
        try {
            if (!STOCK_SHA.equals(sha256(target))) return;
            staged = File.createTempFile("wfm-branding-", ".tmp", target.getParentFile());
            try (InputStream in = context.getAssets().open("file-explorer/wfm.exe");
                 FileOutputStream out = new FileOutputStream(staged)) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                out.getFD().sync();
            }
            if (!BRANDED_SHA.equals(sha256(staged))) throw new IOException("Unexpected File Explorer overlay");
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException | SecurityException e) {
            DiagnosticLog.event(context, "FILE EXPLORER", "Could not install branding; keeping the original executable");
        }
        finally { if (staged != null) staged.delete(); }
    }

    /** Install a side-by-side version. Never overwrite a user file at the reserved path. */
    public static String installManaged(Context context, Container container) {
        File windows = new File(container.getRootDir(), ".wine/drive_c/windows");
        File target = new File(windows, MANAGED_NAME);
        File staged = null;
        try {
            boolean update = Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS);
            if (update) {
                if (Files.isSymbolicLink(target.toPath()) || !target.isFile()) {
                    throw new IOException("Existing managed path is not an app-installed executable");
                }
                String current = sha256(target);
                if (MANAGED_SHA.equals(current)) return MANAGED_NAME;
                if (!knownManagedBuild(current)) throw new IOException("Existing managed path contains a different file");
            }
            staged = File.createTempFile("oblivion-wfm-", ".tmp", windows);
            try (InputStream in = context.getAssets().open("file-explorer/" + MANAGED_NAME);
                 FileOutputStream out = new FileOutputStream(staged)) {
                byte[] buffer = new byte[16384];
                for (int count; (count = in.read(buffer)) != -1; ) out.write(buffer, 0, count);
                out.getFD().sync();
            }
            if (!MANAGED_SHA.equals(sha256(staged))) throw new IOException("Managed File Manager checksum mismatch");
            // A same-directory hard link publishes the complete file without replacing a raced-in file.
            if (update) {
                if (!knownManagedBuild(sha256(target))) throw new IOException("Managed file changed while staging");
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else Files.createLink(target.toPath(), staged.toPath());
            return MANAGED_NAME;
        }
        catch (IOException | SecurityException | UnsupportedOperationException error) {
            DiagnosticLog.exception(context, "FILE EXPLORER", "Managed version unavailable; keeping legacy File Manager", error);
            return LEGACY_NAME;
        }
        finally { if (staged != null) staged.delete(); }
    }

    private static boolean knownManagedBuild(String sha) {
        return PREVIOUS_PREFLIGHT_SHA.equals(sha) || INITIAL_PREFLIGHT_SHA.equals(sha) || FIRST_MANAGED_SHA.equals(sha) || PREVIOUS_MANAGED_SHA.equals(sha);
    }

    private static String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file.toPath())) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            StringBuilder hex = new StringBuilder(64);
            for (byte value : digest.digest()) {
                hex.append(Character.forDigit((value & 255) >> 4, 16));
                hex.append(Character.forDigit(value & 15, 16));
            }
            return hex.toString();
        }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
