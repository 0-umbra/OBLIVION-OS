package com.oblivion.os.core.diagnostics;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small, dependency-free persistent diagnostic log store.
 *
 * The Android-facing wrapper deliberately catches every failure. Keeping the file operations in
 * this class makes writing, rotation, redaction and export preparation unit-testable on the JVM.
 */
public final class DiagnosticLogStore {
    public static final String ACTIVE_FILE_NAME = "diagnostic.log";
    private static final String ARCHIVE_FILE_PREFIX = "diagnostic.";
    private static final String ARCHIVE_FILE_SUFFIX = ".log";
    private static final int COPY_BUFFER_SIZE = 8192;
    private static final int MAX_RECORD_CHARS = 64 * 1024;

    private static final Pattern AUTHORIZATION = Pattern.compile(
            "(?i)(\\bauthorization\\b\\s*[:=]\\s*)(?:(?:bearer|basic)\\s+)?([^\\s,;]+)");
    private static final Pattern BEARER = Pattern.compile(
            "(?i)(\\bbearer\\s+)([a-z0-9._~+\\-/]+=*)");
    private static final Pattern URI_USER_INFO = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]*://)([^\\s/@:]+):([^\\s/@]+)@");
    private static final Pattern SECRET_FLAG = Pattern.compile(
            "(?i)(--(?:password|passwd|passphrase|token|access[-_]?token|refresh[-_]?token|auth|api[-_]?key|client[-_]?secret|secret))(\\s+)(\"[^\"]*\"|'[^']*'|[^\\s,;]+)");
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?i)(\\b[a-z0-9_.-]*(?:password|passwd|pwd|passphrase|token|auth(?:entication)?|api[-_]?key|secret|cookie|session[-_]?id)[a-z0-9_.-]*\\b\\s*(?:=|:)\\s*)(\"[^\"]*\"|'[^']*'|[^\\s,;&]+)");

    private final File directory;
    private final File activeFile;
    private final long maxFileBytes;
    private final int archiveCount;
    private final SimpleDateFormat timestampFormat;

    public DiagnosticLogStore(File directory, long maxFileBytes, int archiveCount) throws IOException {
        if (directory == null) throw new IllegalArgumentException("directory must not be null");
        if (maxFileBytes < 1) throw new IllegalArgumentException("maxFileBytes must be positive");
        if (archiveCount < 0) throw new IllegalArgumentException("archiveCount must not be negative");

        this.directory = directory;
        this.maxFileBytes = maxFileBytes;
        this.archiveCount = archiveCount;
        this.activeFile = new File(directory, ACTIVE_FILE_NAME);
        this.timestampFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        this.timestampFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        ensureDirectory();
    }

    public synchronized void append(String category, String message) throws IOException {
        ensureDirectory();
        String safeCategory = normalizeCategory(category);
        String safeMessage = normalizeMessage(redact(message));
        String record = timestampFormat.format(new Date()) + " [" + safeCategory + "] " + safeMessage + "\n";
        byte[] bytes = record.getBytes(StandardCharsets.UTF_8);

        if (activeFile.isFile() && activeFile.length() > 0 && activeFile.length() + bytes.length > maxFileBytes) {
            rotate();
        }

        try (FileOutputStream output = new FileOutputStream(activeFile, true)) {
            output.write(bytes);
            output.flush();
        }
    }

    /** Returns all retained logs in chronological order (oldest archive first). */
    public synchronized String readAll() throws IOException {
        ensureDirectory();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (int index = archiveCount; index >= 1; index--) copyIfPresent(archiveFile(index), output);
        copyIfPresent(activeFile, output);
        return output.toString(StandardCharsets.UTF_8.name());
    }

    /** Bounded UI read. Keep exports separate so opening Diagnostics never lays out megabytes of text. */
    public synchronized String readRecent(int byteLimit) throws IOException {
        if (byteLimit <= 0) return "";
        byte[] bytes = new byte[byteLimit];
        int start = bytes.length;
        boolean trimmed = false;
        for (int index = 0; index <= archiveCount && start > 0; index++) {
            File file = index == 0 ? activeFile : archiveFile(index);
            if (!file.isFile()) continue;
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                int count = (int)Math.min(input.length(), start);
                start -= count;
                long skipped = input.length() - count;
                input.seek(skipped);
                input.readFully(bytes, start, count);
                trimmed = skipped > 0;
            }
        }
        if (trimmed) {
            for (int i = start; i + 1 < bytes.length; i++) {
                if (bytes[i] == '\n') { start = i + 1; break; }
            }
        }
        return new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
    }

    /**
     * Creates a standalone text export from the retained logs. The content is redacted again so
     * exports stay safe even if a log from an older implementation is present.
     */
    public synchronized File prepareExport(File destination) throws IOException {
        if (destination == null) throw new IllegalArgumentException("destination must not be null");
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Unable to create export directory");
        }

        String retained = redact(readAll());
        String header = "OBLIVION OS diagnostic log export\n"
                + "Generated: " + timestampFormat.format(new Date()) + "\n"
                + "Sensitive values are automatically redacted.\n\n";
        try (BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(destination, false))) {
            output.write(header.getBytes(StandardCharsets.UTF_8));
            output.write(retained.getBytes(StandardCharsets.UTF_8));
            output.flush();
        }
        return destination;
    }

    public synchronized void clear() throws IOException {
        IOException failure = null;
        for (int index = 1; index <= archiveCount; index++) {
            File archive = archiveFile(index);
            if (archive.exists() && !archive.delete()) failure = new IOException("Unable to clear archived diagnostic log");
        }
        if (activeFile.exists() && !activeFile.delete()) failure = new IOException("Unable to clear diagnostic log");
        if (failure != null) throw failure;
    }

    public static String redact(String input) {
        if (input == null) return "";
        String result = URI_USER_INFO.matcher(input).replaceAll("$1[REDACTED]@");
        result = AUTHORIZATION.matcher(result).replaceAll("$1[REDACTED]");
        result = BEARER.matcher(result).replaceAll("$1[REDACTED]");
        result = replaceSecretValues(SECRET_FLAG, result, 1, 2);
        result = replaceSecretValues(SECRET_ASSIGNMENT, result, 1, -1);
        return result;
    }

    private static String replaceSecretValues(Pattern pattern, String input, int prefixGroup, int separatorGroup) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String replacement = matcher.group(prefixGroup)
                    + (separatorGroup > 0 ? matcher.group(separatorGroup) : "")
                    + "[REDACTED]";
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private String normalizeCategory(String category) {
        String value = category == null ? "DIAGNOSTIC" : category.trim().toUpperCase(Locale.US);
        value = value.replaceAll("[^A-Z0-9 _.-]", "_");
        return value.isEmpty() ? "DIAGNOSTIC" : value;
    }

    private String normalizeMessage(String message) {
        String value = message == null ? "" : message;
        value = value.replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n");
        if (value.length() > MAX_RECORD_CHARS) {
            value = value.substring(0, MAX_RECORD_CHARS) + "… [record truncated]";
        }
        return value;
    }

    private void ensureDirectory() throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Unable to create diagnostic log directory");
        }
    }

    private void rotate() throws IOException {
        if (archiveCount == 0) {
            if (activeFile.exists() && !activeFile.delete()) throw new IOException("Unable to rotate diagnostic log");
            return;
        }

        File oldest = archiveFile(archiveCount);
        if (oldest.exists() && !oldest.delete()) throw new IOException("Unable to remove oldest diagnostic log");
        for (int index = archiveCount - 1; index >= 1; index--) {
            File source = archiveFile(index);
            if (source.exists() && !source.renameTo(archiveFile(index + 1))) {
                throw new IOException("Unable to rotate archived diagnostic log");
            }
        }
        if (activeFile.exists() && !activeFile.renameTo(archiveFile(1))) {
            throw new IOException("Unable to archive diagnostic log");
        }
    }

    private File archiveFile(int index) {
        return new File(directory, ARCHIVE_FILE_PREFIX + index + ARCHIVE_FILE_SUFFIX);
    }

    private static void copyIfPresent(File source, ByteArrayOutputStream destination) throws IOException {
        if (!source.isFile()) return;
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(source))) {
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) destination.write(buffer, 0, count);
        }
    }
}
