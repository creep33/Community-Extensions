package com.creep33.burpcem.burp;

import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.store.InstallPaths;
import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BurpExtensionRegistryTest {

    @TempDir
    Path tempDir;

    private InstallPaths paths() {
        return new InstallPaths(tempDir.resolve("managed"));
    }

    private ImportGuard guard() {
        return new ImportGuard(tempDir.resolve("guard.json"), Log.noop());
    }

    private InstalledExtension managed(String id, ExtensionType type) {
        InstalledExtension extension = new InstalledExtension();
        extension.setId(id);
        extension.setOwner(id.split("__")[0]);
        extension.setRepo(id.split("__")[1]);
        extension.setDisplayName(id);
        extension.setInstalledVersion("v1");
        extension.setExtensionType(type);
        extension.setInstalledPath(paths().currentFile(id, type.fileSuffix()).toString());
        return extension;
    }

    private static JsonObject plainEntry(String file, String name) {
        JsonObject entry = new JsonObject();
        entry.addProperty("auto_reload", false);
        entry.addProperty("errors", "ui");
        entry.addProperty("extension_file", file);
        entry.addProperty("extension_type", "java");
        entry.addProperty("loaded", true);
        entry.addProperty("name", name);
        entry.addProperty("output", "ui");
        entry.addProperty("use_ai", false);
        return entry;
    }

    /** A BApp Store entry, with the fields this code knows nothing about. */
    private static JsonObject bappEntry(String uuid, String file, String name) {
        JsonObject entry = plainEntry(file, name);
        entry.addProperty("bapp_uuid", uuid);
        entry.addProperty("bapp_serial_version", 21);
        return entry;
    }

    // ---------------------------------------------------------------- doubles

    /** Burp's measured behaviour: the imported list replaces the current one. */
    private static final class ReplacingBridge implements ConfigBridge {
        JsonArray state = new JsonArray();
        int imports;

        ReplacingBridge(JsonObject... initial) {
            for (JsonObject item : initial) {
                state.add(item);
            }
        }

        @Override
        public String exportUserOptions(String path) {
            return Json.gson().toJson(BurpExtensionRegistry.wrapForImport(state.deepCopy()));
        }

        @Override
        public void importUserOptions(String json) {
            imports++;
            state = BurpExtensionRegistry.extractExtensions(Json.parse(json)).deepCopy();
        }
    }

    /** A backend that appends instead of replacing — the first incident's shape. */
    private static final class AppendingBridge implements ConfigBridge {
        final JsonArray state = new JsonArray();
        int imports;

        AppendingBridge(JsonObject... initial) {
            for (JsonObject item : initial) {
                state.add(item);
            }
        }

        @Override
        public String exportUserOptions(String path) {
            return Json.gson().toJson(BurpExtensionRegistry.wrapForImport(state.deepCopy()));
        }

        @Override
        public void importUserOptions(String json) {
            imports++;
            for (JsonElement element : BurpExtensionRegistry.extractExtensions(Json.parse(json))) {
                state.add(element);
            }
        }
    }

    // ------------------------------------------------------- the happy path

    @Test
    void theUsersOwnEntriesSurviveFieldForField() throws Exception {
        JsonObject bapp = bappEntry("26aaa5de", "bapps\\26aaa5de\\jwt-editor.jar", "JWT Editor");
        JsonObject manual = plainEntry("C:\\tools\\mine.jar", "Mine");
        ReplacingBridge bridge = new ReplacingBridge(bapp, manual);
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA)));

        assertEquals(3, bridge.state.size());
        assertEquals(bapp, bridge.state.get(0),
                "a BApp entry must come through with bapp_uuid and friends intact");
        assertEquals(manual, bridge.state.get(1));
    }

    @Test
    void theNewEntryCarriesTheFieldsBurpWrites() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge();
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA)));

        JsonObject added = bridge.state.get(0).getAsJsonObject();
        assertEquals("java", added.get("extension_type").getAsString());
        assertTrue(added.get("loaded").getAsBoolean());
        assertFalse(added.get("auto_reload").getAsBoolean());
        assertFalse(added.get("use_ai").getAsBoolean());
        assertFalse(added.has("bapp_uuid"), "this is not a BApp Store install");
    }

    @Test
    void registeringTwiceDoesNotSendAnythingTheSecondTime() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge(plainEntry("C:\\tools\\mine.jar", "Mine"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());
        List<InstalledExtension> managed = List.of(managed("owner__repo", ExtensionType.JAVA));

        assertEquals(BurpExtensionRegistry.Outcome.REGISTERED,
                registry.registerMissing(managed).outcome());
        // The import reloads this extension, which immediately tries again.
        assertEquals(BurpExtensionRegistry.Outcome.NO_CHANGE,
                registry.registerMissing(managed).outcome());

        assertEquals(1, bridge.imports, "a second import is how the loop starts");
        assertEquals(2, bridge.state.size());
    }

    @Test
    void tenConsecutiveAttemptsLeaveTheListAtItsCorrectSize() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge(
                plainEntry("C:\\tools\\a.jar", "A"), plainEntry("C:\\tools\\b.jar", "B"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());
        List<InstalledExtension> managed = List.of(managed("owner__repo", ExtensionType.JAVA));

        for (int i = 0; i < 10; i++) {
            registry.registerMissing(managed);
        }

        assertEquals(3, bridge.state.size(), "2 user entries + 1 managed, however many times we ask");
        assertEquals(1, bridge.imports);
    }

    // ------------------------------------------------- detection and recovery

    @Test
    void aBackendThatAppendsIsDetectedAndTheOldListPutBack() throws Exception {
        // The first incident: the list grows instead of being replaced.
        JsonObject a = plainEntry("C:\\tools\\a.jar", "A");
        JsonObject b = plainEntry("C:\\tools\\b.jar", "B");
        AppendingBridge bridge = new AppendingBridge(a, b);
        ImportGuard guard = guard();
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard, Log.noop());

        BurpExtensionRegistry.Report report =
                registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA)));

        assertEquals(BurpExtensionRegistry.Outcome.UNEXPECTED_RESULT, report.outcome());
        assertTrue(guard.isTripped(), "the breaker must stop a second attempt");
        assertTrue(report.message().contains("did not come back as expected"));
    }

    @Test
    void aBackendThatDropsEntriesIsDetectedAndRestored() throws Exception {
        // The second incident: the user's extensions disappeared.
        JsonObject a = plainEntry("C:\\tools\\a.jar", "A");
        JsonObject b = plainEntry("C:\\tools\\b.jar", "B");
        ConfigBridge dropping = new ConfigBridge() {
            JsonArray state = new JsonArray();
            boolean sabotaged;

            {
                state.add(a);
                state.add(b);
            }

            @Override
            public String exportUserOptions(String path) {
                return Json.gson().toJson(BurpExtensionRegistry.wrapForImport(state.deepCopy()));
            }

            @Override
            public void importUserOptions(String json) {
                JsonArray incoming = BurpExtensionRegistry.extractExtensions(Json.parse(json)).deepCopy();
                if (!sabotaged) {
                    // Keep only the last entry, i.e. lose everything the user had.
                    sabotaged = true;
                    JsonArray truncated = new JsonArray();
                    truncated.add(incoming.get(incoming.size() - 1));
                    state = truncated;
                } else {
                    state = incoming;
                }
            }
        };
        ImportGuard guard = guard();
        BurpExtensionRegistry registry = new BurpExtensionRegistry(dropping, paths(), guard, Log.noop());

        BurpExtensionRegistry.Report report =
                registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA)));

        assertEquals(BurpExtensionRegistry.Outcome.UNEXPECTED_RESULT, report.outcome());
        assertTrue(guard.isTripped());
        assertTrue(report.message().contains("restored"),
                "the user must be told their list was put back: " + report.message());

        JsonArray recovered = BurpExtensionRegistry.extractExtensions(
                Json.parse(dropping.exportUserOptions(BurpExtensionRegistry.EXPORT_PATH)));
        assertEquals(2, recovered.size(), "the user's two entries must be back");
        assertEquals(a, recovered.get(0));
        assertEquals(b, recovered.get(1));
    }

    @Test
    void aTrippedBreakerRefusesFurtherImports() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge();
        ImportGuard guard = guard();
        guard.trip("test");
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard, Log.noop());

        assertEquals(BurpExtensionRegistry.Outcome.REFUSED,
                registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA))).outcome());
        assertEquals(0, bridge.imports);
    }

    @Test
    void theCooldownRefusesABackToBackImport() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge();
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        registry.registerMissing(List.of(managed("owner__one", ExtensionType.JAVA)));
        BurpExtensionRegistry.Report second =
                registry.registerMissing(List.of(managed("owner__two", ExtensionType.JAVA)));

        assertEquals(BurpExtensionRegistry.Outcome.REFUSED, second.outcome());
        assertTrue(second.message().contains("seconds ago"));
        assertEquals(1, bridge.imports);
    }

    // ---------------------------------------------------------------- removal

    @Test
    void deregisteringDropsOnlyTheEntryAskedFor() throws Exception {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        JsonObject bapp = bappEntry("26aaa5de", "bapps\\26aaa5de\\jwt-editor.jar", "JWT Editor");
        JsonObject manual = plainEntry("C:\\tools\\mine.jar", "Mine");
        ReplacingBridge bridge = new ReplacingBridge(
                bapp, plainEntry(extension.installedPath(), "owner__repo"), manual);
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        BurpExtensionRegistry.Report report = registry.deregister(List.of(extension.installedPath()));

        assertEquals(BurpExtensionRegistry.Outcome.REGISTERED, report.outcome());
        assertEquals(2, bridge.state.size());
        assertEquals(bapp, bridge.state.get(0), "the user's BApp entry must be untouched");
        assertEquals(manual, bridge.state.get(1));
    }

    @Test
    void deregisteringSomethingBurpNeverListedChangesNothing() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge(plainEntry("C:\\tools\\mine.jar", "Mine"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        BurpExtensionRegistry.Report report =
                registry.deregister(List.of("C:\\somewhere\\never-registered.jar"));

        assertEquals(BurpExtensionRegistry.Outcome.NO_CHANGE, report.outcome());
        assertEquals(0, bridge.imports, "an import that changes nothing must not be sent");
    }

    @Test
    void aRemovalThatLosesSomethingElseIsRestored() throws Exception {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        JsonObject a = plainEntry("C:\\tools\\a.jar", "A");
        JsonObject ours = plainEntry(extension.installedPath(), "owner__repo");
        ConfigBridge greedy = new ConfigBridge() {
            JsonArray state = new JsonArray();
            boolean sabotaged;

            {
                state.add(a);
                state.add(ours);
            }

            @Override
            public String exportUserOptions(String path) {
                return Json.gson().toJson(BurpExtensionRegistry.wrapForImport(state.deepCopy()));
            }

            @Override
            public void importUserOptions(String json) {
                JsonArray incoming = BurpExtensionRegistry.extractExtensions(Json.parse(json)).deepCopy();
                if (!sabotaged) {
                    sabotaged = true;
                    state = new JsonArray();   // removes one entry too many
                } else {
                    state = incoming;
                }
            }
        };
        ImportGuard guard = guard();
        BurpExtensionRegistry registry = new BurpExtensionRegistry(greedy, paths(), guard, Log.noop());

        BurpExtensionRegistry.Report report = registry.deregister(List.of(extension.installedPath()));

        assertEquals(BurpExtensionRegistry.Outcome.UNEXPECTED_RESULT, report.outcome());
        assertTrue(guard.isTripped());
        JsonArray recovered = BurpExtensionRegistry.extractExtensions(
                Json.parse(greedy.exportUserOptions(BurpExtensionRegistry.EXPORT_PATH)));
        assertEquals(2, recovered.size(), "both entries must be back");
    }

    @Test
    void aTrippedBreakerRefusesRemovalToo() throws Exception {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        ReplacingBridge bridge = new ReplacingBridge(plainEntry(extension.installedPath(), "owner__repo"));
        ImportGuard guard = guard();
        guard.trip("test");
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard, Log.noop());

        assertEquals(BurpExtensionRegistry.Outcome.REFUSED,
                registry.deregister(List.of(extension.installedPath())).outcome());
        assertEquals(1, bridge.state.size(), "nothing may be removed while the breaker is on");
    }

    @Test
    void movingAnExtensionToANewPathIsOneWriteNotTwo() throws Exception {
        // A script extension switching from a single file to a repository tree
        // changes its entry point path. Two separate imports would reload Burp
        // twice and the cooldown would block the second, leaving Burp pointing
        // at a file that is gone.
        InstalledExtension moved = managed("Quitten__Autorize", ExtensionType.PYTHON);
        String oldPath = paths().currentDir("Quitten__Autorize")
                .resolve("Quitten__Autorize.py").toString();
        JsonObject mine = plainEntry("C:\\tools\\mine.jar", "Mine");
        ReplacingBridge bridge = new ReplacingBridge(mine, plainEntry(oldPath, "Autorize"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        BurpExtensionRegistry.Report report = registry.apply(List.of(oldPath), List.of(moved));

        assertEquals(BurpExtensionRegistry.Outcome.REGISTERED, report.outcome());
        assertEquals(1, bridge.imports, "the move must be a single write");
        assertEquals(2, bridge.state.size());
        assertEquals(mine, bridge.state.get(0), "the user's entry is untouched");
        assertEquals(moved.installedPath(),
                bridge.state.get(1).getAsJsonObject().get("extension_file").getAsString());
    }

    // ------------------------------------------------------------- missingFrom

    @Test
    void everythingAlreadyListedMeansNothingIsMissing() {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        JsonArray current = new JsonArray();
        current.add(plainEntry(extension.installedPath(), "owner__repo"));

        assertTrue(BurpExtensionRegistry.missingFrom(current, List.of(extension), paths()).isEmpty());
    }

    @Test
    void aDifferentlySpelledPathForTheSameFileCountsAsPresent() {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        JsonArray current = new JsonArray();
        current.add(plainEntry(paths().extensionDir("owner__repo").resolve("current").resolve("..")
                .resolve("current").resolve("owner__repo.jar").toString(), "owner__repo"));

        assertTrue(BurpExtensionRegistry.missingFrom(current, List.of(extension), paths()).isEmpty(),
                "paths must be compared after normalisation");
    }

    @Test
    void somethingHalfwayThroughBeingUninstalledIsNeverReAdded() {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        extension.setPendingRemoval(true);

        assertTrue(BurpExtensionRegistry.missingFrom(new JsonArray(), List.of(extension), paths()).isEmpty());
    }

    @Test
    void anExtensionWithNoInstalledFileIsNeverRegistered() {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        extension.setInstalledPath(null);

        assertTrue(BurpExtensionRegistry.missingFrom(new JsonArray(), List.of(extension), paths()).isEmpty());
    }

    @Test
    void aDuplicateInTheManifestIsOnlySentOnce() {
        assertEquals(1, BurpExtensionRegistry.missingFrom(new JsonArray(),
                List.of(managed("owner__repo", ExtensionType.JAVA),
                        managed("owner__repo", ExtensionType.JAVA)),
                paths()).size());
    }

    @Test
    void theEntryUsesBurpsVocabularyForTheExtensionType() {
        JsonArray entries = BurpExtensionRegistry.entriesFor(
                List.of(managed("owner__pyext", ExtensionType.PYTHON)));

        assertEquals("python", entries.get(0).getAsJsonObject().get("extension_type").getAsString());
    }

    // ------------------------------------------------------------- duplicates

    @Test
    void managedDuplicatesAreDetectedAndReported() throws Exception {
        InstalledExtension extension = managed("owner__repo", ExtensionType.JAVA);
        ReplacingBridge bridge = new ReplacingBridge(
                plainEntry(extension.installedPath(), "owner__repo"),
                plainEntry(extension.installedPath(), "owner__repo"),
                plainEntry("C:\\tools\\mine.jar", "Mine"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        List<String> duplicates = registry.findManagedDuplicates();

        assertEquals(1, duplicates.size());
        assertTrue(duplicates.get(0).contains("listed 2 times"));
    }

    @Test
    void aUsersOwnDuplicateIsNotOurBusiness() throws Exception {
        ReplacingBridge bridge = new ReplacingBridge(
                plainEntry("C:\\tools\\mine.jar", "Mine"), plainEntry("C:\\tools\\mine.jar", "Mine"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        assertTrue(registry.findManagedDuplicates().isEmpty());
    }

    // ------------------------------------------------------------- export guards

    private static final class FixedBridge implements ConfigBridge {
        private final String export;
        private final RuntimeException failure;
        String imported;

        FixedBridge(String export, RuntimeException failure) {
            this.export = export;
            this.failure = failure;
        }

        @Override
        public String exportUserOptions(String path) {
            if (failure != null) {
                throw failure;
            }
            return export;
        }

        @Override
        public void importUserOptions(String json) {
            imported = json;
        }
    }

    @Test
    void anEmptyExportAbortsWithoutImporting() {
        FixedBridge bridge = new FixedBridge("", null);
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        assertThrows(RegistryException.class,
                () -> registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA))));
        assertNull(bridge.imported);
    }

    @Test
    void anUnparseableExportAbortsWithoutImporting() {
        FixedBridge bridge = new FixedBridge("{not json", null);
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        assertThrows(RegistryException.class, () -> registry.registerMissing(List.of()));
        assertNull(bridge.imported);
    }

    @Test
    void aFailingExportAbortsWithoutImporting() {
        FixedBridge bridge = new FixedBridge(null, new IllegalStateException("Burp said no"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths(), guard(), Log.noop());

        assertThrows(RegistryException.class, () -> registry.registerMissing(List.of()));
        assertNull(bridge.imported);
    }

    @Test
    void aBackupOfTheListIsWrittenBeforeAnyChange() throws Exception {
        InstallPaths paths = paths();
        ReplacingBridge bridge = new ReplacingBridge(plainEntry("C:\\tools\\manual.jar", "Manual"));
        BurpExtensionRegistry registry = new BurpExtensionRegistry(bridge, paths, guard(), Log.noop());

        registry.registerMissing(List.of(managed("owner__repo", ExtensionType.JAVA)));

        List<Path> backups = new ArrayList<>();
        try (var stream = Files.list(paths.backupsDir())) {
            stream.forEach(backups::add);
        }
        assertEquals(1, backups.size());
        assertTrue(Files.readString(backups.get(0)).contains("manual.jar"));
    }

    // ------------------------------------------------------------- wrapper shapes

    @Test
    void extractHandlesEveryKnownWrapperShape() {
        JsonArray array = new JsonArray();
        array.add(plainEntry("/a.jar", "a"));

        assertSame(array, BurpExtensionRegistry.extractExtensions(array));
        assertEquals(array, BurpExtensionRegistry.extractExtensions(
                BurpExtensionRegistry.wrapForImport(array)));

        JsonObject halfNested = new JsonObject();
        JsonObject extender = new JsonObject();
        extender.add("extensions", array);
        halfNested.add("extender", extender);
        assertEquals(array, BurpExtensionRegistry.extractExtensions(halfNested));

        JsonObject flat = new JsonObject();
        flat.add("extensions", array);
        assertEquals(array, BurpExtensionRegistry.extractExtensions(flat));
    }

    @Test
    void extractRejectsSomethingItDoesNotUnderstand() {
        JsonObject unknown = new JsonObject();
        unknown.addProperty("proxy", "settings");
        assertThrows(IllegalArgumentException.class,
                () -> BurpExtensionRegistry.extractExtensions(unknown));
    }

    @Test
    void importPayloadHasTheShapeBurpExpects() {
        JsonElement extensions = Json.path(
                BurpExtensionRegistry.wrapForImport(new JsonArray()),
                "user_options", "extender", "extensions");
        assertNotNull(extensions);
        assertTrue(extensions.isJsonArray());
    }
}
