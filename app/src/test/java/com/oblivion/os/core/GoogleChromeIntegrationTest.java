package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

public class GoogleChromeIntegrationTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void allowlistsOnlyOfficialGoogleDownloadUrls() {
        assertTrue(GoogleChromeIntegration.isAllowedOfficialDownloadUrl(
                "https://dl.google.com/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertTrue(GoogleChromeIntegration.isAllowedOfficialDownloadUrl(
                "https://dl.google.com/chrome/install/ChromeStandaloneSetup64.exe"));

        assertFalse(GoogleChromeIntegration.isAllowedOfficialDownloadUrl(
                "http://dl.google.com/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedOfficialDownloadUrl(
                "https://example.com/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedOfficialDownloadUrl(
                "https://dl.google.com/update2/installers/ChromeSetup.exe"));
    }

    @Test
    public void redirectAllowlistPermitsOnlyHttpsGoogleDownloadHostsOnStandardPort() {
        assertTrue(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertTrue(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com:443/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertTrue(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://edgedl.me.gvt1.com/edgedl/release2/chrome/installer.msi"));
        assertTrue(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://redirector.gvt1.com/edgedl/release2/chrome/installer.msi"));
        assertTrue(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://www.google.com/chrome/"));

        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "http://dl.google.com/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com:8443/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com:80/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com:/dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://arbitrary.google.com/chrome.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com./dl/chrome/install/googlechromestandaloneenterprise64.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://google.com.evil.example/chrome.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://user:pass@dl.google.com/chrome.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com\\@evil.example/chrome.msi"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl(
                "https://dl.google.com/chrome.msi\r\nX-Injected: 1"));
        assertFalse(GoogleChromeIntegration.isAllowedRedirectUrl("not-a-url"));
    }

    @Test
    public void validatesMsiAndPeHeadersAndRejectsSmallStubs() {
        byte[] msiHeader = {
                (byte)0xD0, (byte)0xCF, (byte)0x11, (byte)0xE0,
                (byte)0xA1, (byte)0xB1, (byte)0x1A, (byte)0xE1
        };
        byte[] peHeader = {'M', 'Z', 0x00, 0x00};
        byte[] htmlHeader = {'<', '!', 'D', 'O', 'C', 'T', 'Y', 'P'};
        long validSize = 20L * 1024L * 1024L;
        long stubSize = 2L * 1024L * 1024L;

        assertTrue(GoogleChromeIntegration.isValidMsiInstaller(msiHeader, validSize));
        assertFalse(GoogleChromeIntegration.isValidMsiInstaller(msiHeader, stubSize));
        assertFalse(GoogleChromeIntegration.isValidMsiInstaller(htmlHeader, validSize));
        assertFalse(GoogleChromeIntegration.isValidMsiInstaller(new byte[]{1, 2}, validSize));

        assertTrue(GoogleChromeIntegration.isValidPeInstaller(peHeader, validSize));
        assertFalse(GoogleChromeIntegration.isValidPeInstaller(peHeader, stubSize));
        assertFalse(GoogleChromeIntegration.isValidPeInstaller(htmlHeader, validSize));
    }

    @Test
    public void buildLaunchArgumentsIncludesWineCompatibilityAndPersistentProfile() {
        String args = GoogleChromeIntegration.buildLaunchArguments(GoogleChromeIntegration.USER_DATA_DOS_PATH);

        assertTrue(args.contains("--no-sandbox"));
        assertTrue(args.contains("--disable-gpu"));
        assertTrue(args.contains("--disable-gpu-compositing"));
        assertTrue(args.contains("--disable-gpu-sandbox"));
        assertTrue(args.contains("--user-data-dir=\"C:\\users\\xuser\\AppData\\Local\\Google\\Chrome\\User Data\""));
        assertFalse(args.contains("--kiosk"));
        assertFalse(args.contains("--start-fullscreen"));
        assertFalse(args.contains("--test-type"));
    }

    @Test
    public void buildDesktopEntryRoundTripsThroughShortcutParser() {
        String expectedDosPath = "C:\\users\\xuser\\Desktop\\Google Chrome.lnk";
        String desktopEntry = GoogleChromeIntegration.buildDesktopEntry(expectedDosPath, "google-chrome");

        String execValue = null;
        for (String line : desktopEntry.split("\n")) {
            if (line.startsWith("Exec=")) {
                execValue = line.substring("Exec=".length());
                break;
            }
        }
        assertNotNull(execValue);

        String parsedPath = StringUtils.unescapeDOSPath(execValue.substring(execValue.lastIndexOf("wine ") + 4));
        assertEquals(expectedDosPath, parsedPath);
        assertTrue(parsedPath.endsWith(".lnk"));
        assertTrue(desktopEntry.contains("Icon=google-chrome\n"));
        assertTrue(desktopEntry.contains("StartupWMClass=chrome.exe\n"));
        assertTrue(desktopEntry.contains("box64Preset=CONSERVATIVE\n"));
    }

    @Test
    public void buildInitialPreferencesEscapesWindowsPaths() {
        assertEquals(
                "{\n"
                        + "  \"download\": {\n"
                        + "    \"default_directory\": \"D:\\\\\",\n"
                        + "    \"prompt_for_download\": false\n"
                        + "  }\n"
                        + "}\n",
                GoogleChromeIntegration.buildInitialPreferencesJson("D:\\"));
        assertTrue(GoogleChromeIntegration.buildInitialPreferencesJson("C:\\users\\xuser\\Downloads")
                .contains("\"C:\\\\users\\\\xuser\\\\Downloads\""));
    }

    @Test
    public void resolvesSystemAndPerUserChromeInstallations() throws Exception {
        File containerRoot = temporaryFolder.newFolder("container");
        assertNull(GoogleChromeIntegration.resolveChromeInstallation(containerRoot));

        File perUserChrome = new File(containerRoot,
                ".wine/drive_c/users/xuser/AppData/Local/Google/Chrome/Application/chrome.exe");
        assertTrue(perUserChrome.getParentFile().mkdirs());
        assertTrue(perUserChrome.createNewFile());

        GoogleChromeIntegration.ChromeInstallation resolvedPerUser =
                GoogleChromeIntegration.resolveChromeInstallation(containerRoot);
        assertNotNull(resolvedPerUser);
        assertEquals("C:\\users\\xuser\\AppData\\Local\\Google\\Chrome\\Application\\chrome.exe",
                resolvedPerUser.dosPath);

        File systemChrome = new File(containerRoot,
                ".wine/drive_c/Program Files/Google/Chrome/Application/chrome.exe");
        assertTrue(systemChrome.getParentFile().mkdirs());
        assertTrue(systemChrome.createNewFile());

        GoogleChromeIntegration.ChromeInstallation resolvedSystem =
                GoogleChromeIntegration.resolveChromeInstallation(containerRoot);
        assertNotNull(resolvedSystem);
        assertEquals("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
                resolvedSystem.dosPath);
    }
}
