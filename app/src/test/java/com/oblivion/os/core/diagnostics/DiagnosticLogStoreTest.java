package com.oblivion.os.core.diagnostics;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class DiagnosticLogStoreTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void appendWritesTimestampedPersistentEvent() throws Exception {
        File directory = temporaryFolder.newFolder("writing");
        DiagnosticLogStore store = new DiagnosticLogStore(directory, 4096, 2);

        store.append("startup", "Container startup requested");

        String retained = new DiagnosticLogStore(directory, 4096, 2).readAll();
        assertTrue(retained.matches("(?s).*\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z \\[STARTUP] Container startup requested\\n.*"));
    }

    @Test
    public void appendRotatesAndBoundsRetainedFiles() throws Exception {
        File directory = temporaryFolder.newFolder("rotation");
        DiagnosticLogStore store = new DiagnosticLogStore(directory, 150, 2);

        for (int index = 0; index < 10; index++) {
            store.append("rotation", "event-" + index + "-abcdefghijklmnopqrstuvwxyz0123456789");
        }

        File[] files = directory.listFiles((dir, name) -> name.startsWith("diagnostic") && name.endsWith(".log"));
        assertTrue(files != null && files.length <= 3);
        for (File file : files) assertTrue(file.length() <= 150);

        String retained = store.readAll();
        assertTrue(retained.contains("event-9-"));
        assertFalse(retained.contains("event-0-"));
    }

    @Test
    public void recentViewIsBoundedAndDoesNotChangeWhatGetsExported() throws Exception {
        DiagnosticLogStore store = new DiagnosticLogStore(temporaryFolder.newFolder(), 110, 3);
        store.append("session", "initialized Wine desktop");
        store.append("session", "Explorer window closed");
        store.append("session", "teardown ended");

        String recent = store.readRecent(120);
        assertTrue(recent.getBytes(StandardCharsets.UTF_8).length <= 120);
        assertTrue(recent.contains("Explorer window closed"));
        assertTrue(recent.endsWith("teardown ended\n"));
        assertFalse(recent.contains("initialized Wine desktop"));
        assertTrue(store.readAll().contains("initialized Wine desktop"));
    }

    @Test
    public void redactRemovesCommonSecretFormsWithoutRemovingCommand() {
        String source = "/bin/wine app.exe --password hunter2 --token=abc123 "
                + "API_KEY='key-value' Authorization: Bearer bearer-value "
                + "https://user:private@example.test/resource";

        String redacted = DiagnosticLogStore.redact(source);

        assertTrue(redacted.contains("/bin/wine app.exe"));
        assertTrue(redacted.contains("[REDACTED]"));
        assertFalse(redacted.contains("hunter2"));
        assertFalse(redacted.contains("abc123"));
        assertFalse(redacted.contains("key-value"));
        assertFalse(redacted.contains("bearer-value"));
        assertFalse(redacted.contains("private"));
    }

    @Test
    public void prepareExportCombinesRetainedLogsAndRedactsAgain() throws Exception {
        File directory = temporaryFolder.newFolder("export-logs");
        DiagnosticLogStore store = new DiagnosticLogStore(directory, 4096, 2);
        store.append("process", "launch command=/bin/wine game.exe token=do-not-export");
        File destination = new File(temporaryFolder.newFolder("exports"), "diagnostics.txt");

        File prepared = store.prepareExport(destination);
        String content = new String(Files.readAllBytes(prepared.toPath()), StandardCharsets.UTF_8);

        assertTrue(prepared.isFile());
        assertTrue(content.contains("OBLIVION OS diagnostic log export"));
        assertTrue(content.contains("launch command=/bin/wine game.exe"));
        assertTrue(content.contains("token=[REDACTED]"));
        assertFalse(content.contains("do-not-export"));
    }
}
