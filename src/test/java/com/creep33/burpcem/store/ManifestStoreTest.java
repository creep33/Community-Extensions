package com.creep33.burpcem.store;

import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.Manifest;
import com.creep33.burpcem.model.SourceType;
import com.creep33.burpcem.util.Log;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManifestStoreTest {

    @TempDir
    Path tempDir;

    private ManifestStore store() {
        return new ManifestStore(new InstallPaths(tempDir), Log.noop());
    }

    private static InstalledExtension sample() {
        InstalledExtension extension = new InstalledExtension();
        extension.setId("owner__repo");
        extension.setOwner("owner");
        extension.setRepo("repo");
        extension.setDisplayName("Sample");
        extension.setSourceType(SourceType.RELEASE_ASSET);
        extension.setInstalledVersion("v1.2.3");
        extension.setInstalledRef("v1.2.3");
        extension.setSha256("abc123");
        extension.setExtensionType(ExtensionType.JAVA);
        extension.setInstalledPath("/somewhere/ext.jar");
        return extension;
    }

    @Test
    void missingFileYieldsAnEmptyManifest() throws IOException {
        Manifest manifest = store().load();
        assertEquals(0, manifest.extensions().size());
        assertEquals(Manifest.CURRENT_SCHEMA_VERSION, manifest.schemaVersion());
    }

    @Test
    void roundTripPreservesEveryPersistedField() throws IOException {
        ManifestStore store = store();
        Manifest manifest = new Manifest();
        manifest.put(sample());
        store.save(manifest);

        InstalledExtension loaded = store.load().byId("owner__repo").orElseThrow();
        assertEquals("Sample", loaded.displayName());
        assertEquals("v1.2.3", loaded.installedVersion());
        assertEquals("abc123", loaded.sha256());
        assertEquals(ExtensionType.JAVA, loaded.extensionType());
        assertEquals(SourceType.RELEASE_ASSET, loaded.sourceType());
    }

    @Test
    void mutateAppliesAndPersists() throws IOException {
        ManifestStore store = store();
        store.mutate(manifest -> manifest.put(sample()));
        store.mutate(manifest -> manifest.byId("owner__repo").orElseThrow().setAutoUpdate(true));

        assertTrue(store.load().byId("owner__repo").orElseThrow().autoUpdate());
    }

    @Test
    void noTemporaryFileIsLeftBehindAfterASave() throws IOException {
        ManifestStore store = store();
        store.save(new Manifest());
        assertFalse(Files.exists(tempDir.resolve("manifest.json.tmp")));
        assertTrue(Files.exists(tempDir.resolve("manifest.json")));
    }

    @Test
    void anInterruptedWriteIsRecoveredFromTheTemporaryFile() throws IOException {
        Files.createDirectories(tempDir);
        Manifest manifest = new Manifest();
        manifest.put(sample());
        Files.writeString(tempDir.resolve("manifest.json.tmp"),
                com.creep33.burpcem.util.Json.gson().toJson(manifest), StandardCharsets.UTF_8);

        Manifest loaded = store().load();

        assertEquals(1, loaded.extensions().size());
        assertTrue(Files.exists(tempDir.resolve("manifest.json")));
    }

    @Test
    void corruptJsonIsQuarantinedRatherThanDiscarded() throws IOException {
        Files.createDirectories(tempDir);
        Files.writeString(tempDir.resolve("manifest.json"), "{ this is not json", StandardCharsets.UTF_8);

        Manifest loaded = store().load();

        assertEquals(0, loaded.extensions().size());
        try (var stream = Files.list(tempDir)) {
            assertTrue(stream.anyMatch(path -> path.getFileName().toString().startsWith("manifest.corrupt-")),
                    "the unreadable manifest must be kept for the user to inspect");
        }
    }
}
