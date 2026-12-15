package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class NetworkHelperTest {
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
    }
}
