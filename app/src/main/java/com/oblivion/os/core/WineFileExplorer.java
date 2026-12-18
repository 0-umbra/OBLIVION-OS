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
