package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class ProcessHelperEnvironmentTest {
    @Test
    public void removesGuestLibraryPathBeforeAndroidInterpreterStarts() {
        Map<String, String> nativeEnvironment = new HashMap<>();
        nativeEnvironment.put("LD_LIBRARY_PATH", "/android/native/libs");
        nativeEnvironment.put("ANDROID_VALUE", "preserved");
        EnvVars guestEnvironment = new EnvVars();
        guestEnvironment.put("LD_LIBRARY_PATH", "/rootfs/usr/lib");
        guestEnvironment.put("BOX64_LD_LIBRARY_PATH", "/rootfs/lib/x86_64-linux-gnu");

        ProcessHelper.applyEnvironment(
                nativeEnvironment, guestEnvironment, "LD_LIBRARY_PATH");

        assertFalse(nativeEnvironment.containsKey("LD_LIBRARY_PATH"));
        assertEquals("preserved", nativeEnvironment.get("ANDROID_VALUE"));
        assertEquals("/rootfs/lib/x86_64-linux-gnu",
                nativeEnvironment.get("BOX64_LD_LIBRARY_PATH"));
    }
}
