package com.oblivion.os.xenvironment;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** Installs the unsigned USB ID backport without reinstalling the RootFS or prefixes. */
public final class BundledWineBus {
    private static final byte[] ORIGINAL = hex("aa3d963ec7a96ac30658dc84038f38ef2e801b819d726b085a09869e6696a827");
    private static final byte[] PATCHED = hex("9c6c45dafb79374eaaa684f85872297c620d436ad5842b8ee44da376e8cb08d6");
    private static final int SIZE = 39232;

    private BundledWineBus() {}

    public static void apply(Context context, RootFS rootFS) {
        Path library = new File(rootFS.getRootDir(), "opt/wine/lib/wine/x86_64-unix/winebus.so").toPath();
        try {
            if (!Files.isRegularFile(library, LinkOption.NOFOLLOW_LINKS) || Files.size(library) != SIZE) return;
            if (!Arrays.equals(ORIGINAL, digest(library))) return;
            Path staging = Files.createTempFile(library.getParent(), "winebus-", ".tmp");
            try (InputStream asset = context.getAssets().open("wine-fixes/winebus.so")) {
                Files.copy(asset, staging, StandardCopyOption.REPLACE_EXISTING);
                if (!Arrays.equals(PATCHED, digest(staging))) throw new IOException("Unexpected Wine bus asset");
                Os.chmod(staging.toString(), Os.stat(library.toString()).st_mode & 0777);
                Files.move(staging, library, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                Log.i("BundledWineBus", "Installed unsigned USB ID backport");
            } finally {
                Files.deleteIfExists(staging);
            }
        } catch (IOException | ErrnoException e) {
            // Keep the original library on failure, so the guest can still start.
            Log.w("BundledWineBus", "Could not install unsigned USB ID backport", e);
        }
    }

    private static byte[] digest(Path file) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static byte[] hex(String value) {
        byte[] data = new byte[value.length() / 2];
        for (int i = 0; i < data.length; i++) data[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return data;
    }
}
