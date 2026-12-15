package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

public class NetworkHelperTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Test
    public void formatsCommonAndNonStandardIpv4Netmasks() {
        assertEquals("0.0.0.0", NetworkHelper.formatNetmask(0, false));
        assertEquals("255.0.0.0", NetworkHelper.formatNetmask(8, false));
        assertEquals("255.255.240.0", NetworkHelper.formatNetmask(20, false));
        assertEquals("255.255.252.0", NetworkHelper.formatNetmask(22, false));
        assertEquals("255.255.254.0", NetworkHelper.formatNetmask(23, false));
        assertEquals("255.255.255.0", NetworkHelper.formatNetmask(24, false));
        assertEquals("255.255.255.128", NetworkHelper.formatNetmask(25, false));
        assertEquals("255.255.255.255", NetworkHelper.formatNetmask(32, false));
        assertEquals("", NetworkHelper.formatNetmask(33, false));
        assertEquals("", NetworkHelper.formatNetmask(-1, false));
    }

    @Test
    public void formatsIpv6Netmasks() {
        assertEquals("::", NetworkHelper.formatNetmask(0, true));
        assertEquals("ffff:ffff::", NetworkHelper.formatNetmask(32, true));
        assertEquals("ffff:ffff:ffff:ffff::", NetworkHelper.formatNetmask(64, true));
        assertEquals("ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff", NetworkHelper.formatNetmask(128, true));
        assertEquals("", NetworkHelper.formatNetmask(129, true));
    }

    @Test
    public void singleArgFormatNetmaskPreservesBackwardCompatibility() {
        assertEquals("255.0.0.0", NetworkHelper.formatNetmask(8));
        assertEquals("255.255.0.0", NetworkHelper.formatNetmask(16));
        assertEquals("255.255.255.0", NetworkHelper.formatNetmask(24));
        assertEquals("255.255.255.255", NetworkHelper.formatNetmask(32));
        assertEquals("ffff:ffff:ffff:ffff::", NetworkHelper.formatNetmask(64));
    }

    @Test
    public void formatResolvConfUsesActiveNetworkDnsAndDeduplicates() {
        String result = NetworkHelper.formatResolvConf(Arrays.asList(
                "192.168.1.1",
                "fe80::1%wlan0",
                "192.168.1.1",
                "2001:4860:4860::8888",
                "10.0.0.53",
                "1.1.1.1"));

        // Global/IPv4 servers are preferred ahead of link-local IPv6 and capped at 3 (glibc MAXNS).
        assertEquals(
                "nameserver 192.168.1.1\n"
                        + "nameserver 2001:4860:4860::8888\n"
                        + "nameserver 10.0.0.53\n",
                result);
    }

    @Test
    public void formatResolvConfRejectsMalformedEntriesAndFallsBackWhenEmpty() {
        String fallback = NetworkHelper.formatResolvConf(Arrays.asList(
                null,
                "",
                "example.com",
                "8.8.8.8\nnameserver 1.2.3.4",
                "999.1.1.1"));

        assertEquals("nameserver 8.8.8.8\nnameserver 8.8.4.4\n", fallback);
        assertEquals("nameserver 8.8.8.8\nnameserver 8.8.4.4\n",
                NetworkHelper.formatResolvConf(Collections.emptyList()));
    }

    @Test
    public void formatEtcHostsPreservesLoopbackMappings() {
        assertEquals("127.0.0.1\tlocalhost\n::1\tlocalhost\n", NetworkHelper.formatEtcHosts());
        assertEquals("127.0.0.1\tlocalhost\n::1\tlocalhost\n", NetworkHelper.mergeEtcHosts(null));
    }

    @Test
    public void mergeEtcHostsPreservesCustomEntriesAndCommentsWhenLocalhostMissing() {
        String existing = "# Custom host mappings\r\n"
                + "192.168.1.25\tnas.local\r\n"
                + "127.0.1.1\toblivion-box # local name\r\n"
                + "10.0.0.5\tapi.internal api2.internal\r\n";

        assertEquals(
                "127.0.0.1\tlocalhost\n"
                        + "::1\tlocalhost\n"
                        + "# Custom host mappings\n"
                        + "192.168.1.25\tnas.local\n"
                        + "127.0.1.1\toblivion-box # local name\n"
                        + "10.0.0.5\tapi.internal api2.internal\n",
                NetworkHelper.mergeEtcHosts(existing));
    }

    @Test
    public void mergeEtcHostsRemovesDuplicateAndConflictingLocalhostWhileKeepingAliases() {
        String existing = "127.0.0.1 localhost\n"
                + "127.0.0.1\tLOCALHOST\n"
                + "::1   localhost.\n"
                + "::1\tip6-localhost\tlocalhost\n"
                + "127.0.0.1\tlocalhost dev.local # dev alias\n"
                + "192.168.1.50\tlocalhost\n"
                + "192.168.1.51\tlocalhost office.lan # keep host\n"
                + "not-an-ip\tbad.example\n"
                + "192.168.1.60\n";

        String merged = NetworkHelper.mergeEtcHosts(existing);
        assertEquals(
                "127.0.0.1\tlocalhost\n"
                        + "::1\tlocalhost\n"
                        + "::1\tip6-localhost\n"
                        + "127.0.0.1\tdev.local\t# dev alias\n"
                        + "192.168.1.51\toffice.lan\t# keep host\n",
                merged);
        // Verify idempotence on repeated updates.
        assertEquals(merged, NetworkHelper.mergeEtcHosts(merged));
    }

    @Test
    public void updateEtcHostsFileWritesAtomicallyAndPreservesExistingEntries() throws Exception {
        File etcDir = new File(temporaryFolder.getRoot(), "etc");
        File hostsFile = new File(etcDir, "hosts");

        NetworkHelper.updateEtcHostsFile(hostsFile);
        assertTrue(hostsFile.isFile());
        assertEquals("127.0.0.1\tlocalhost\n::1\tlocalhost\n",
                new String(Files.readAllBytes(hostsFile.toPath()), StandardCharsets.UTF_8));

        String existing = "192.168.1.5\tlocalhost\n"
                + "127.0.0.1 localhost\n"
                + "127.0.0.1 localhost\n"
                + "10.20.30.40\tcustom.lan\n";
        Files.write(hostsFile.toPath(), existing.getBytes(StandardCharsets.UTF_8));

        NetworkHelper.updateEtcHostsFile(hostsFile);
        String updated = new String(Files.readAllBytes(hostsFile.toPath()), StandardCharsets.UTF_8);
        assertEquals(
                "127.0.0.1\tlocalhost\n"
                        + "::1\tlocalhost\n"
                        + "10.20.30.40\tcustom.lan\n",
                updated);
        assertFalse(updated.contains("192.168.1.5"));

        // Confirm no stray temporary files remain beside hosts.
        File[] files = etcDir.listFiles();
        assertEquals(1, files.length);
        assertEquals("hosts", files[0].getName());
    }
}
