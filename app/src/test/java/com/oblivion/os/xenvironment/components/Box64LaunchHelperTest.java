package com.oblivion.os.xenvironment.components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

public class Box64LaunchHelperTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void launchRecordsExecutableWrapperAsBox64ArgvZero() throws Exception {
        File root = temporaryFolder.newFolder("rootfs");
        File loader = new File(root, "usr/lib/ld-linux-aarch64.so.1");
        File libraries = new File(root, "usr/lib");
        File box64 = new File(root, "usr/local/bin/box64");
        File wrapper = new File(root, "tmp/box64-reexec");

        String command = Box64LaunchHelper.buildLaunchCommand(
                loader, libraries, box64, wrapper, "wine explorer /desktop=shell,1280x720");

        assertEquals(loader.getAbsolutePath() + " --library-path " + libraries.getAbsolutePath()
                + " --argv0 " + wrapper.getAbsolutePath() + " " + box64.getAbsolutePath()
                + " wine explorer /desktop=shell,1280x720", command);
    }

    @Test
    public void wrapperRoutesNestedWineLoaderExecThroughArm64Loader() throws Exception {
        File root = temporaryFolder.newFolder("wrapper-rootfs");
        File loader = new File(root, "usr/lib/ld-linux-aarch64.so.1");
        File libraries = new File(root, "usr/lib");
        File box64 = new File(root, "usr/local/bin/box64");
        File wrapper = new File(root, "tmp/box64-reexec");

        String script = Box64LaunchHelper.buildReexecWrapper(
                loader, libraries, box64, wrapper);

        assertTrue(script.startsWith("#!/system/bin/sh\n"));
        assertTrue(script.contains("exec '" + loader.getAbsolutePath() + "' --library-path '"
                + libraries.getAbsolutePath() + "' --argv0 '" + wrapper.getAbsolutePath()
                + "' '" + box64.getAbsolutePath() + "' \"$@\""));
        assertTrue(script.contains("OBLIVION Box64 re-exec target: $1"));
        assertFalse("The shell cannot unset a bad linker environment before it starts",
                script.contains("LD_LIBRARY_PATH"));
    }

    @Test
    public void preservesCallerGuestLibrariesInBox64SpecificPath() {
        assertEquals("/custom/x86_64:/rootfs/lib/x86_64-linux-gnu",
                Box64LaunchHelper.mergeGuestLibraryPath(
                        "/rootfs/lib/x86_64-linux-gnu", "/custom/x86_64"));
        assertEquals("/rootfs/lib/x86_64-linux-gnu",
                Box64LaunchHelper.mergeGuestLibraryPath(
                        "/rootfs/lib/x86_64-linux-gnu", ""));
    }

    @Test
    public void resolvesWineFromSelectedDistributionPath() throws Exception {
        File mainBin = temporaryFolder.newFolder("main-wine-bin");
        File selectedBin = temporaryFolder.newFolder("selected-wine-bin");
        File wine = new File(selectedBin, "wine");
        assertTrue(wine.createNewFile());

        File resolved = Box64LaunchHelper.resolveExecutable(
                "wine", selectedBin.getAbsolutePath() + ":" + mainBin.getAbsolutePath());

        assertEquals(wine.getAbsolutePath(), resolved.getAbsolutePath());
    }
}
