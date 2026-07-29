package com.creep33.burpcem.store;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsTest {

    private Settings settings() {
        return new Settings(PreferenceStore.inMemory());
    }

    @Test
    void defaultsAreTheSafeOnes() {
        Settings settings = settings();
        assertTrue(settings.checkOnStartup(), "checking is on, installing is not");
        assertFalse(settings.includePrereleases());
        assertEquals(Settings.DEFAULT_MAX_DOWNLOAD_MB, settings.maxDownloadMb());
        assertEquals(Settings.DEFAULT_RETAINED_VERSIONS, settings.retainedVersions());
        assertEquals("", settings.githubToken());
        assertFalse(settings.hasProxy());
    }

    @Test
    void nonsensicalNumbersAreClampedRatherThanCrashing() {
        PreferenceStore store = PreferenceStore.inMemory();
        store.setString("burpcem.maxDownloadMb", "-17");
        store.setString("burpcem.retainedVersions", "not a number");
        Settings settings = new Settings(store);

        assertEquals(1, settings.maxDownloadMb());
        assertEquals(Settings.DEFAULT_RETAINED_VERSIONS, settings.retainedVersions());
    }

    @Test
    void clearingTheTokenRemovesIt() {
        Settings settings = settings();
        settings.setGithubToken("  ghp_example  ");
        assertEquals("ghp_example", settings.githubToken());

        settings.setGithubToken("   ");
        assertEquals("", settings.githubToken());
    }

    @Test
    void aProxyNeedsBothHostAndPort() {
        Settings settings = settings();
        settings.setProxy("proxy.internal", 0);
        assertFalse(settings.hasProxy());

        settings.setProxy("proxy.internal", 8080);
        assertTrue(settings.hasProxy());
        assertEquals(8080, settings.proxyPort());
    }

    @Test
    void maxDownloadBytesFollowsTheMegabyteSetting() {
        Settings settings = settings();
        settings.setMaxDownloadMb(2);
        assertEquals(2L * 1024 * 1024, settings.maxDownloadBytes());
    }
}
