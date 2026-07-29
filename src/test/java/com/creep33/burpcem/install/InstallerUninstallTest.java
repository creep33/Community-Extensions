package com.creep33.burpcem.install;

import com.creep33.burpcem.burp.BurpExtensionRegistry;
import com.creep33.burpcem.burp.ConfigBridge;
import com.creep33.burpcem.burp.ImportGuard;
import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.store.InstallPaths;
import com.creep33.burpcem.store.ManifestStore;
import com.creep33.burpcem.store.PreferenceStore;
import com.creep33.burpcem.store.Settings;
import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Uninstall has an awkward property: removing the entry from Burp's list makes
 * Burp reload every extension, which unloads this one and interrupts the thread
 * doing the uninstall. These tests pin down that the job still completes.
 */
class InstallerUninstallTest {

    @TempDir
    Path tempDir;

    private InstallPaths paths;
    private ManifestStore manifestStore;
    private Settings settings;

    @BeforeEach
    void setUp() throws IOException {
        paths = new InstallPaths(tempDir.resolve("managed"));
        paths.createDirectories();
        manifestStore = new ManifestStore(paths, Log.noop());
        settings = new Settings(PreferenceStore.inMemory());
    }

    /** Burp's measured behaviour: the imported list replaces the current one. */
    private static final class ReplacingBridge implements ConfigBridge {
        JsonArray state = new JsonArray();

        @Override
        public String exportUserOptions(String path) {
            return Json.gson().toJson(wrap(state.deepCopy()));
        }

        @Override
        public void importUserOptions(String json) {
            state = Json.path(Json.parse(json), "user_options", "extender", "extensions")
                    .getAsJsonArray().deepCopy();
        }

        static JsonObject wrap(JsonArray extensions) {
            JsonObject extender = new JsonObject();
            extender.add("extensions", extensions);
            JsonObject userOptions = new JsonObject();
            userOptions.add("extender", extender);
            JsonObject root = new JsonObject();
            root.add("user_options", userOptions);
            return root;
        }
    }

    private static JsonObject entry(String file, String name) {
        JsonObject entry = new JsonObject();
        entry.addProperty("extension_file", file);
        entry.addProperty("extension_type", "java");
        entry.addProperty("loaded", true);
        entry.addProperty("name", name);
        return entry;
    }

    private Installer installer(ConfigBridge bridge) {
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths,
                new ImportGuard(tempDir.resolve("guard.json"), Log.noop()), Log.noop());
        return new Installer(null, manifestStore, paths, settings, registry, Log.noop());
    }

    private InstalledExtension installOnDisk(String id) throws IOException {
        Path live = paths.currentFile(id, ".jar");
        Files.createDirectories(live.getParent());
        Files.writeString(live, "not really a jar");
        Files.createDirectories(paths.versionDir(id, "v1"));
        Files.writeString(paths.versionDir(id, "v1").resolve("orig.jar"), "archived");

        InstalledExtension extension = new InstalledExtension();
        extension.setId(id);
        extension.setOwner(id.split("__")[0]);
        extension.setRepo(id.split("__")[1]);
        extension.setDisplayName(id.split("__")[1]);
        extension.setInstalledVersion("v1");
        extension.setExtensionType(ExtensionType.JAVA);
        extension.setInstalledPath(live.toString());
        manifestStore.mutate(manifest -> manifest.put(extension));
        return extension;
    }

    @Test
    void aNormalUninstallRemovesTheEntryAndTheFiles() throws IOException {
        InstalledExtension extension = installOnDisk("xtormin__Dynamic-Variables");
        ReplacingBridge bridge = new ReplacingBridge();
        bridge.state.add(entry("C:\\tools\\mine.jar", "Mine"));
        bridge.state.add(entry(extension.installedPath(), "Dynamic-Variables"));

        UninstallOutcome outcome = installer(bridge).uninstall(extension.id());

        assertTrue(outcome.completed(), outcome.message());
        assertEquals(1, bridge.state.size(), "only the user's own entry is left");
        assertFalse(Files.exists(paths.extensionDir(extension.id())));
        assertTrue(manifestStore.load().byId(extension.id()).isEmpty());
    }

    @Test
    void anUninstallCutShortAfterDeregisteringIsFinishedAtTheNextStart() throws IOException {
        InstalledExtension extension = installOnDisk("xtormin__Dynamic-Variables");

        // Burp unloading this extension mid-uninstall: the import succeeds, then
        // the thread is interrupted and file work throws with a null message.
        ConfigBridge interrupting = new ConfigBridge() {
            final ReplacingBridge delegate = new ReplacingBridge();

            {
                delegate.state.add(entry(extension.installedPath(), "Dynamic-Variables"));
            }

            @Override
            public String exportUserOptions(String path) {
                return delegate.exportUserOptions(path);
            }

            @Override
            public void importUserOptions(String json) {
                delegate.importUserOptions(json);
                Thread.currentThread().interrupt();
            }
        };

        Installer installer = installer(interrupting);
        try {
            installer.uninstall(extension.id());
        } catch (IOException expected) {
            // ClosedByInterruptException and friends carry no message at all.
            assertFalse(Installer.describe(expected).equals("null"),
                    "a message-less failure must still read as something");
        } finally {
            Thread.interrupted();   // clear the flag the way a fresh load would
        }

        // The intent survived on disk even if the deletion did not run.
        assertTrue(manifestStore.load().byId(extension.id())
                .map(InstalledExtension::pendingRemoval).orElse(false),
                "the uninstall must be recorded as unfinished");

        List<String> finished = installer.finishPendingRemovals();

        assertEquals(List.of("Dynamic-Variables"), finished);
        assertFalse(Files.exists(paths.extensionDir(extension.id())));
        assertTrue(manifestStore.load().byId(extension.id()).isEmpty());
    }

    @Test
    void aRefusedDeregistrationDeletesNothingAndClearsTheFlag() throws IOException {
        InstalledExtension extension = installOnDisk("owner__repo");
        ReplacingBridge bridge = new ReplacingBridge();
        bridge.state.add(entry(extension.installedPath(), "repo"));

        ImportGuard guard = new ImportGuard(tempDir.resolve("guard.json"), Log.noop());
        guard.trip("test");
        Installer installer = new Installer(null, manifestStore, paths, settings,
                new BurpExtensionRegistry(bridge, paths, guard, Log.noop()), Log.noop());

        UninstallOutcome outcome = installer.uninstall(extension.id());

        assertFalse(outcome.completed());
        assertTrue(Files.exists(paths.currentFile(extension.id(), ".jar")),
                "nothing may be deleted while Burp still points at it");
        assertEquals(1, bridge.state.size());
        assertFalse(manifestStore.load().byId(extension.id()).orElseThrow().pendingRemoval(),
                "an abandoned uninstall must not leave the extension marked for removal");
    }

    @Test
    void aMessagelessFailureIsDescribedAsSomethingUseful() {
        assertEquals("NullPointerException", Installer.describe(new NullPointerException()));
        assertTrue(Installer.describe(new ClosedByInterruptException()).contains("interrupted"));
        assertEquals("boom", Installer.describe(new IOException("boom")));
        assertEquals("unknown error", Installer.describe(null));
    }
}
