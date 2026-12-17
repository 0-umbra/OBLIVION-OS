package com.oblivion.os.core.diagnostics;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Crash-safe Android entry point for the persistent diagnostic log. */
public final class DiagnosticLog {
    private static final String TAG = "OBLIVION-Diagnostics";
    private static final long MAX_FILE_BYTES = 512L * 1024L;
    private static final int ARCHIVE_COUNT = 3;
    private static final String LOG_DIRECTORY = "diagnostics";
    private static final String EXPORT_DIRECTORY = "diagnostic-exports";
    private static final String EXPORT_FILE_NAME = "oblivion-os-diagnostics.txt";

    private static DiagnosticLogStore store;
    private static String storePath;

    private DiagnosticLog() {}

    public static void event(Context context, String category, String message) {
        try {
            getStore(context).append(category, message);
        }
        catch (Throwable failure) {
            // Diagnostics are best effort and must never alter startup behavior.
            Log.w(TAG, "Unable to write diagnostic event", failure);
        }
    }

    public static void exception(Context context, String category, String message, Throwable throwable) {
        try {
            StringBuilder details = new StringBuilder(message == null ? "" : message);
            if (throwable != null) {
                if (details.length() > 0) details.append("; ");
                details.append(throwable.getClass().getName());
                if (throwable.getMessage() != null && !throwable.getMessage().isEmpty()) {
                    details.append(": ").append(throwable.getMessage());
                }
                StringWriter stack = new StringWriter();
                throwable.printStackTrace(new PrintWriter(stack));
                details.append("\n").append(stack);
            }
            getStore(context).append(category, details.toString());
        }
        catch (Throwable failure) {
            Log.w(TAG, "Unable to write diagnostic exception", failure);
        }
    }

    public static String read(Context context) {
        try {
            String content = getStore(context).readRecent(16 * 1024);
            return content.isEmpty() ? "No diagnostic events have been recorded." : content;
        }
        catch (Throwable failure) {
            Log.w(TAG, "Unable to read diagnostic log", failure);
            return "Unable to read the diagnostic log.";
        }
    }

    public static File prepareExport(Context context) {
        try {
            File destination = new File(new File(context.getFilesDir(), EXPORT_DIRECTORY), EXPORT_FILE_NAME);
            return getStore(context).prepareExport(destination);
        }
        catch (Throwable failure) {
            Log.w(TAG, "Unable to prepare diagnostic export", failure);
            return null;
        }
    }

    public static boolean clear(Context context) {
        try {
            getStore(context).clear();
            return true;
        }
        catch (Throwable failure) {
            Log.w(TAG, "Unable to clear diagnostic log", failure);
            return false;
        }
    }

    public static String redact(String value) {
        try {
            return DiagnosticLogStore.redact(value);
        }
        catch (Throwable ignored) {
            return "[diagnostic detail unavailable]";
        }
    }

    private static synchronized DiagnosticLogStore getStore(Context context) throws Exception {
        Context appContext = context.getApplicationContext();
        File directory = new File(appContext.getFilesDir(), LOG_DIRECTORY);
        String path = directory.getAbsolutePath();
        if (store == null || !path.equals(storePath)) {
            store = new DiagnosticLogStore(directory, MAX_FILE_BYTES, ARCHIVE_COUNT);
            storePath = path;
        }
        return store;
    }
}
