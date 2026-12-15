package com.oblivion.os.xenvironment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.oblivion.os.core.EnvVars;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

public class RootFSPathRelocatorTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void buildsEqualLengthAliasFromCurrentApplicationDataDirectory() {
        File dataDir = new File("/data/user/0/com.oblivion.os");

        File alias = RootFSPathRelocator.buildAliasPath(dataDir);

        assertTrue(alias.getAbsolutePath().startsWith(dataDir.getAbsolutePath() + File.separator));
        assertEquals(RootFSPathRelocator.LEGACY_ROOT_PATH.getBytes(StandardCharsets.UTF_8).length,
                alias.getAbsolutePath().getBytes(StandardCharsets.UTF_8).length);
        assertFalse(alias.getAbsolutePath().contains("com.winlator"));
    }

    @Test
    public void relocatesCompiledWinePathsWithoutChangingBinaryLayout() throws Exception {
        File binary = temporaryFolder.newFile("wineserver");
        File alias = RootFSPathRelocator.buildAliasPath(
                new File("/data/user/0/com.oblivion.os"));
        byte[] legacy = RootFSPathRelocator.LEGACY_ROOT_PATH.getBytes(StandardCharsets.UTF_8);
        byte[] firstSuffix = "/tmp/.wine-%u".getBytes(StandardCharsets.UTF_8);
        byte[] secondSuffix = "/tmp/.wine-%u/server-%llx-%llx".getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write(new byte[(64 * 1024) - 10]); // Force a match across the scan boundary.
        content.write(legacy);
        content.write(firstSuffix);
        content.write(0);
        content.write(legacy);
        content.write(secondSuffix);
        content.write(0);
        try (FileOutputStream output = new FileOutputStream(binary)) {
            output.write(content.toByteArray());
        }
        long originalLength = binary.length();

        int replacements = RootFSPathRelocator.relocateFile(
                binary, alias.getAbsolutePath());

        byte[] relocated = Files.readAllBytes(binary.toPath());
        String relocatedStrings = new String(relocated, StandardCharsets.ISO_8859_1);
        assertEquals(2, replacements);
        assertEquals(originalLength, binary.length());
        assertFalse(relocatedStrings.contains("/data/data/com.winlator/files/rootfs"));
        assertTrue(relocatedStrings.contains(alias.getAbsolutePath() + "/tmp/.wine-%u"));
        assertTrue(relocatedStrings.contains(
                alias.getAbsolutePath() + "/tmp/.wine-%u/server-%llx-%llx"));
    }

    @Test
    public void relocatesPersistedGuestEnvironmentPathsToActualRootFS() {
        EnvVars environment = new EnvVars();
        environment.put("TMPDIR", "/data/data/com.winlator/files/rootfs/tmp");
        environment.put("WINEPREFIX", "/data/data/com.winlator/files/rootfs/home/xuser/.wine");
        environment.put("COMPATIBILITY_IDENTIFIER", "Software\\Winlator");
        File root = new File("/data/user/0/com.oblivion.os/files/rootfs");

        int relocated = RootFSPathRelocator.relocateEnvironment(environment, root);

        assertEquals(2, relocated);
        assertEquals(root.getAbsolutePath() + "/tmp", environment.get("TMPDIR"));
        assertEquals(root.getAbsolutePath() + "/home/xuser/.wine",
                environment.get("WINEPREFIX"));
        assertEquals("Software\\Winlator", environment.get("COMPATIBILITY_IDENTIFIER"));
    }

    @Test
    public void excludesContainerHomeWhileRelocatingSystemRuntimeFiles() throws Exception {
        File root = temporaryFolder.newFolder("rootfs");
        File systemFile = new File(root, "usr/lib/runtime.conf");
        File containerFile = new File(root, "home/xuser/.wine/user.reg");
        assertTrue(systemFile.getParentFile().mkdirs());
        assertTrue(containerFile.getParentFile().mkdirs());
        Files.write(systemFile.toPath(),
                (RootFSPathRelocator.LEGACY_ROOT_PATH + "/tmp").getBytes(StandardCharsets.UTF_8));
        Files.write(containerFile.toPath(),
                (RootFSPathRelocator.LEGACY_ROOT_PATH + "/drive_c").getBytes(StandardCharsets.UTF_8));
        File alias = RootFSPathRelocator.buildAliasPath(
                new File("/data/user/0/com.oblivion.os"));

        RootFSPathRelocator.Stats stats = RootFSPathRelocator.relocateDirectory(
                root, alias.getAbsolutePath(),
                Collections.singleton(new File(root, "home").getAbsolutePath()));

        assertEquals(1, stats.scannedFiles);
        assertEquals(1, stats.patchedFiles);
        assertEquals(1, stats.replacements);
        assertFalse(new String(Files.readAllBytes(systemFile.toPath()), StandardCharsets.UTF_8)
                .contains("com.winlator"));
        assertTrue(new String(Files.readAllBytes(containerFile.toPath()), StandardCharsets.UTF_8)
                .contains("/data/data/com.winlator/files/rootfs"));
    }
}
