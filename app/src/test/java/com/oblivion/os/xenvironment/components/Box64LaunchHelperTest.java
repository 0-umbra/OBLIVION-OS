package com.oblivion.os.xenvironment.components;

import static org.junit.Assert.assertEquals;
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
        File box64 = new File(root, "usr/local/bin/box64");
        File wrapper = new File(root, "tmp/box64-reexec");

        String command = Box64LaunchHelper.buildLaunchCommand(
                loader, box64, wrapper, "wine explorer /desktop=shell,1280x720");

        assertEquals(loader.getAbsolutePath() + " --argv0 " + wrapper.getAbsolutePath() + " "
                + box64.getAbsolutePath() + " wine explorer /desktop=shell,1280x720", command);
    }

    @Test
    public void wrapperRoutesNestedWineLoaderExecThroughArm64Loader() throws Exception {
        File root = temporaryFolder.newFolder("wrapper-rootfs");
        File loader = new File(root, "usr/lib/ld-linux-aarch64.so.1");
        File box64 = new File(root, "usr/local/bin/box64");
        File wrapper = new File(root, "tmp/box64-reexec");

        String script = Box64LaunchHelper.buildReexecWrapper(loader, box64, wrapper);

        assertTrue(script.startsWith("#!/system/bin/sh\n"));
        assertTrue(script.contains("exec '" + loader.getAbsolutePath() + "' --argv0 '"
                + wrapper.getAbsolutePath() + "' '" + box64.getAbsolutePath() + "' \"$@\""));
        assertTrue(script.contains("OBLIVION Box64 re-exec target: $1"));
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
