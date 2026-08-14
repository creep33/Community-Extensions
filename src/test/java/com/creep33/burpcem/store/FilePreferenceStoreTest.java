package com.creep33.burpcem.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FilePreferenceStoreTest {

    @Test
    void valuesSurviveANewStoreOverTheSameFile(@TempDir Path dir) {
        Path file = dir.resolve("settings.json");
        Settings first = new Settings(new FilePreferenceStore(file));
        first.setGithubToken("ghp_example");
        first.setRetainedVersions(7);
        first.setCheckOnStartup(false);

        // The whole point: a second load, standing in for the reload after a
        // self-update, still has the token.
        Settings second = new Settings(new FilePreferenceStore(file));
        assertEquals("ghp_example", second.githubToken());
        assertEquals(7, second.retainedVersions());
        assertFalse(second.checkOnStartup());
    }

    @Test
    void deletingRemovesTheKeyFromTheFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("settings.json");
        FilePreferenceStore store = new FilePreferenceStore(file);
        store.setString("burpcem.githubToken", "ghp_example");
        store.delete("burpcem.githubToken");

        assertNull(new FilePreferenceStore(file).getString("burpcem.githubToken"));
        assertFalse(Files.readString(file, StandardCharsets.UTF_8).contains("ghp_example"),
                "a deleted token must not stay behind in the file");
    }

    @Test
    void theFileIsWrittenOnlyWhenSomethingChanges(@TempDir Path dir) {
        Path file = dir.resolve("settings.json");
        FilePreferenceStore store = new FilePreferenceStore(file);
        assertFalse(Files.exists(file), "an untouched store writes nothing");

        store.delete("burpcem.githubToken");
        assertFalse(Files.exists(file), "deleting an absent key writes nothing");

        store.setString("burpcem.proxyHost", "127.0.0.1");
        assertTrue(Files.exists(file));
    }

    @Test
    void migrationCarriesBurpsValuesOverAndClearsTheOldCopy(@TempDir Path dir) {
        PreferenceStore legacy = PreferenceStore.inMemory();
        legacy.setString("burpcem.githubToken", "ghp_example");
        legacy.setString("burpcem.retainedVersions", "5");

        Path file = dir.resolve("settings.json");
        FilePreferenceStore store = new FilePreferenceStore(file);
        assertEquals(2, store.migrateOnceFrom(legacy, Settings.keys()));

        assertEquals("ghp_example", new Settings(store).githubToken());
        assertNull(legacy.getString("burpcem.githubToken"),
                "the token must not be left behind in Burp's configuration");
    }

    @Test
    void migrationDoesNotRunOverAFileThatAlreadyExists(@TempDir Path dir) {
        Path file = dir.resolve("settings.json");
        new FilePreferenceStore(file).setString("burpcem.githubToken", "ghp_current");

        PreferenceStore legacy = PreferenceStore.inMemory();
        legacy.setString("burpcem.githubToken", "ghp_stale");

        FilePreferenceStore store = new FilePreferenceStore(file);
        assertEquals(0, store.migrateOnceFrom(legacy, Settings.keys()));
        assertEquals("ghp_current", store.getString("burpcem.githubToken"));
        assertEquals("ghp_stale", legacy.getString("burpcem.githubToken"),
                "nothing was migrated, so nothing may be deleted");
    }

    @Test
    void unreadableFileFallsBackToDefaultsInsteadOfFailingToLoad(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("settings.json");
        Files.writeString(file, "{ this is not json", StandardCharsets.UTF_8);

        Settings settings = new Settings(new FilePreferenceStore(file));
        assertEquals("", settings.githubToken());
        assertEquals(Settings.DEFAULT_RETAINED_VERSIONS, settings.retainedVersions());
    }

    @Test
    void everySettingsKeyIsListedForMigration(@TempDir Path dir) {
        Path file = dir.resolve("settings.json");
        FilePreferenceStore store = new FilePreferenceStore(file);
        Settings settings = new Settings(store);
        settings.setInstallRoot(dir.resolve("elsewhere"));
        settings.setGithubToken("ghp_example");
        settings.setCheckOnStartup(false);
        settings.setIncludePrereleases(true);
        settings.setMaxDownloadMb(42);
        settings.setRetainedVersions(4);
        settings.setProxy("127.0.0.1", 8080);
        settings.setSelfManage(false);
        settings.setSelfAdoptRetryAt(123L);

        List<String> keys = Settings.keys();
        for (String key : keys) {
            assertTrue(store.getString(key) != null, key + " is written by Settings but missing from keys()");
        }
    }
}
