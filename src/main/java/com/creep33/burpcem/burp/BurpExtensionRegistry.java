package com.creep33.burpcem.burp;

import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.store.InstallPaths;
import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Adds extensions to Burp's {@code user_options.extender.extensions} list.
 *
 * <h2>What Burp actually does</h2>
 *
 * <p>There is no Montoya call to load an extension, so the only route is
 * {@code importUserOptionsFromJson}. Getting this right took two incidents on a
 * real profile, both recorded in {@code dev/spike-notes.md}:</p>
 *
 * <ul>
 *   <li><b>The import replaces {@code extender.extensions} with exactly what it
 *       is given.</b> Measured: a payload of one entry left a list of one entry
 *       and removed everything else the user had. So the payload must always be
 *       the complete list — existing entries included, copied field for field.</li>
 *   <li><b>The import makes Burp reload every extension in the list</b>,
 *       including this one. An import is therefore a self-restart, which is why
 *       nothing here may ever run automatically.</li>
 *   <li><b>Entries carry fields this code does not know about</b> —
 *       {@code bapp_uuid}, {@code bapp_serial_version}, {@code auto_reload},
 *       {@code use_ai}. Existing entries are passed through as-is rather than
 *       rebuilt, so nothing is silently dropped.</li>
 * </ul>
 *
 * <p>One thing remains unexplained: in the first incident the list doubled on
 * every pass, which replacement semantics alone do not account for. Because the
 * mechanism is not fully understood, this class does not rely on understanding
 * it. It verifies the result of every write and puts the old list back if the
 * result is not exactly what was asked for.</p>
 *
 * <h2>The rules this class follows</h2>
 *
 * <ul>
 *   <li>It never runs on its own. Only a deliberate user action reaches here.</li>
 *   <li>Existing entries are copied through untouched; only entries that are
 *       genuinely absent get added.</li>
 *   <li>Every import goes through {@link ImportGuard}: a cooldown, a ceiling per
 *       window, and a circuit breaker.</li>
 *   <li>After importing, the list is re-read. If the result is not exactly what
 *       was asked for, the previous list is restored and the breaker trips.</li>
 *   <li><b>It never removes an entry the user put there.</b> Uninstall does not
 *       try to deregister; {@link #removalInstructions} tells the user what to
 *       remove by hand.</li>
 * </ul>
 */
public final class BurpExtensionRegistry {

    /** Path argument passed to {@code exportUserOptionsAsJson}. */
    public static final String EXPORT_PATH = "user_options.extender.extensions";

    private static final int MAX_BACKUPS = 20;

    /** Result of a registration attempt. */
    public enum Outcome {
        /** Everything managed was already registered; nothing was sent. */
        NO_CHANGE,
        /** Missing entries were added and the result verified. */
        REGISTERED,
        /** The guard refused: cooldown, window ceiling, or breaker tripped. */
        REFUSED,
        /** Burp did something other than what was asked; the breaker is now tripped. */
        UNEXPECTED_RESULT
    }

    /** What happened, in enough detail for the UI to say something useful. */
    public static final class Report {
        private final Outcome outcome;
        private final int added;
        private final int totalBefore;
        private final int totalAfter;
        private final String message;

        Report(Outcome outcome, int added, int totalBefore, int totalAfter, String message) {
            this.outcome = outcome;
            this.added = added;
            this.totalBefore = totalBefore;
            this.totalAfter = totalAfter;
            this.message = message;
        }

        public Outcome outcome() {
            return outcome;
        }

        public int added() {
            return added;
        }

        public int totalBefore() {
            return totalBefore;
        }

        public int totalAfter() {
            return totalAfter;
        }

        public String message() {
            return message;
        }

        public boolean changedAnything() {
            return outcome == Outcome.REGISTERED;
        }
    }

    private final ConfigBridge bridge;
    private final InstallPaths paths;
    private final ImportGuard guard;
    private final Log log;

    public BurpExtensionRegistry(ConfigBridge bridge, InstallPaths paths, ImportGuard guard, Log log) {
        this.bridge = bridge;
        this.paths = paths;
        this.guard = guard;
        this.log = log;
    }

    public ImportGuard guard() {
        return guard;
    }

    /**
     * Adds any managed extension Burp does not already have. Call this only in
     * response to something the user asked for.
     */
    public synchronized Report registerMissing(List<InstalledExtension> managed) throws RegistryException {
        return apply(List.of(), managed);
    }

    /**
     * Removes the entries pointing at {@code files} from Burp's extension list.
     *
     * <p>Possible because the import replaces the list: the payload is the
     * current list with those entries filtered out. Same verification and same
     * rollback as adding — the risk is identical, since both rewrite the whole
     * list.</p>
     */
    public synchronized Report deregister(Collection<String> files) throws RegistryException {
        return apply(files, List.of());
    }

    /**
     * Removes {@code remove} and adds whatever in {@code managed} is missing, in
     * a single write.
     *
     * <p>One write rather than two matters: an extension whose file moved needs
     * its old entry dropped and a new one added, and doing that as two imports
     * would make Burp reload twice and hit the cooldown in between — leaving the
     * list in the half-applied state for as long as it lasted.</p>
     */
    public synchronized Report apply(Collection<String> remove, List<InstalledExtension> managed)
            throws RegistryException {
        Set<String> doomed = new LinkedHashSet<>();
        for (String file : remove) {
            String normalised = normalise(file);
            if (normalised != null) {
                doomed.add(normalised);
            }
        }

        JsonArray current = readCurrent();

        JsonArray kept = new JsonArray();
        int removed = 0;
        for (JsonElement element : current) {
            String file = element.isJsonObject()
                    ? normalise(Json.optString(element.getAsJsonObject(), "extension_file", null))
                    : null;
            if (file != null && doomed.contains(file)) {
                removed++;
            } else {
                kept.add(element);
            }
        }

        List<InstalledExtension> missing = missingFrom(kept, managed, paths);
        if (removed == 0 && missing.isEmpty()) {
            return new Report(Outcome.NO_CHANGE, 0, current.size(), current.size(),
                    "Burp's extension list already matches what is installed.");
        }

        ImportGuard.Decision decision = guard.check();
        if (decision != ImportGuard.Decision.ALLOWED) {
            return new Report(Outcome.REFUSED, 0, current.size(), current.size(), guard.explain(decision));
        }

        backup(current);

        // The import replaces the list, so the payload is everything that stays
        // — untouched, with every field Burp put on it — plus ours.
        JsonArray desired = kept.deepCopy();
        for (JsonElement entry : entriesFor(missing)) {
            desired.add(entry);
        }

        return write(current, desired, removed + missing.size(), describeChange(removed, missing.size()));
    }

    private static String describeChange(int removed, int added) {
        if (removed > 0 && added > 0) {
            return "Replaced " + removed + " entry/entries with " + added + " in Burp's extension list";
        }
        if (removed > 0) {
            return "Removed " + removed + " entry/entries from Burp's extension list";
        }
        return "Added " + added + " entry/entries to Burp's extension list";
    }

    /** Sends {@code desired}, then verifies it or puts {@code before} back. */
    private Report write(JsonArray before, JsonArray desired, int affected, String successPrefix)
            throws RegistryException {
        guard.recordImport();
        try {
            bridge.importUserOptions(Json.gson().toJson(wrapForImport(desired)));
        } catch (RuntimeException e) {
            throw new RegistryException("Burp rejected the new extension list: " + e.getMessage(), e);
        }
        return verifyOrRestore(before, desired, affected, successPrefix);
    }

    /**
     * Re-reads the list and confirms it is exactly what was asked for. If it is
     * not — anything lost, anything duplicated, any change in size — the
     * previous list is put back and the breaker trips.
     *
     * <p>This exists because the failure mode here is other people's data. Being
     * sure the write was correct matters more than the write succeeding.</p>
     */
    private Report verifyOrRestore(JsonArray before, JsonArray desired, int affected, String successPrefix) {
        JsonArray after;
        try {
            after = readCurrent();
        } catch (RegistryException e) {
            guard.trip("the extension list could not be re-read after the change.");
            return new Report(Outcome.UNEXPECTED_RESULT, affected, before.size(), -1,
                    "The change was sent but the result could not be verified: " + e.getMessage()
                            + " Check Settings > Extensions.");
        }

        String problem = describeProblem(desired, after);
        if (problem == null) {
            log.info(successPrefix + " (" + before.size() + " -> " + after.size() + " entries).");
            return new Report(Outcome.REGISTERED, affected, before.size(), after.size(),
                    successPrefix + " (" + before.size() + " -> " + after.size() + ").");
        }

        log.error("Burp's extension list is not what was asked for: " + problem
                + " Restoring the previous list.", null);
        String restoreNote = restore(before);
        guard.trip(problem);

        return new Report(Outcome.UNEXPECTED_RESULT, 0, before.size(), after.size(),
                "Burp's extension list did not come back as expected: " + problem + "\n\n" + restoreNote
                        + "\n\nNo further changes will be made until you clear the block. "
                        + "Check Settings > Extensions before you do.");
    }

    /**
     * Compares the result against what was asked for, entry by entry.
     *
     * <p>Deliberately compared against {@code desired} rather than the previous
     * list: that is the one invariant that holds whether entries were being
     * added or removed.</p>
     *
     * @return a description of what is wrong, or {@code null} when all is well
     */
    private static String describeProblem(JsonArray desired, JsonArray after) {
        if (after.size() != desired.size()) {
            return "expected " + desired.size() + " entries, found " + after.size() + ".";
        }
        Map<String, Integer> wanted = countByFile(desired);
        Map<String, Integer> found = countByFile(after);
        for (Map.Entry<String, Integer> entry : wanted.entrySet()) {
            if (found.getOrDefault(entry.getKey(), 0) < entry.getValue()) {
                return "an entry that should be there is missing: " + entry.getKey() + ".";
            }
        }
        for (Map.Entry<String, Integer> entry : found.entrySet()) {
            int expected = wanted.getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > expected) {
                return entry.getKey() + " is listed " + entry.getValue()
                        + " times, expected " + expected + ".";
            }
        }
        return null;
    }

    /** Best-effort put-it-back. Reports honestly whether it worked. */
    private String restore(JsonArray before) {
        try {
            bridge.importUserOptions(Json.gson().toJson(wrapForImport(before.deepCopy())));
        } catch (RuntimeException e) {
            return "Restoring the previous list also failed (" + e.getMessage()
                    + "). A copy of it is in " + paths.backupsDir() + ".";
        }
        try {
            JsonArray restored = readCurrent();
            if (restored.size() == before.size()) {
                return "The previous list of " + before.size() + " entries has been restored.";
            }
            return "Tried to restore the previous list but it now has " + restored.size()
                    + " entries instead of " + before.size() + ". A copy is in " + paths.backupsDir() + ".";
        } catch (RegistryException e) {
            return "Sent the previous list back but could not verify it. A copy is in "
                    + paths.backupsDir() + ".";
        }
    }

    /** Fallback text for when deregistration could not be carried out. */
    public static String removalInstructions(InstalledExtension extension) {
        return "Burp's extension list could not be updated, so its entry for "
                + extension.displayName() + " is still there. Remove it yourself under "
                + "Settings > Extensions:\n\n" + extension.installedPath();
    }

    /** Managed files Burp currently has listed more than once. */
    public synchronized List<String> findManagedDuplicates() throws RegistryException {
        List<String> duplicates = new ArrayList<>();
        countByFile(readCurrent()).forEach((file, count) -> {
            if (count > 1 && paths.isManagedPath(file)) {
                duplicates.add(file + " (listed " + count + " times)");
            }
        });
        return duplicates;
    }

    /** Absolute paths of managed extensions Burp currently has registered. */
    public synchronized Set<String> registeredManagedPaths() throws RegistryException {
        Set<String> result = new LinkedHashSet<>();
        for (JsonElement element : readCurrent()) {
            if (!element.isJsonObject()) {
                continue;
            }
            String file = Json.optString(element.getAsJsonObject(), "extension_file", null);
            if (paths.isManagedPath(file)) {
                result.add(normalise(file));
            }
        }
        return result;
    }

    private JsonArray readCurrent() throws RegistryException {
        String raw;
        try {
            raw = bridge.exportUserOptions(EXPORT_PATH);
        } catch (RuntimeException e) {
            throw new RegistryException("Could not read Burp's extension list: " + e.getMessage(), e);
        }
        if (raw == null || raw.isBlank()) {
            throw new RegistryException("Burp returned an empty extension configuration.");
        }
        try {
            return extractExtensions(Json.parse(raw));
        } catch (RuntimeException e) {
            // The exact shape Burp returns here has moved around and is not
            // fully pinned down, so keep a sample of it: without one this is
            // undiagnosable after the fact.
            throw new RegistryException("Could not find the extension list in what Burp exported ("
                    + e.getMessage() + "). The export began: " + sample(raw), e);
        }
    }

    /** First few hundred characters of an export, for a diagnosable error. */
    private static String sample(String raw) {
        String flattened = raw.replaceAll("\\s+", " ").trim();
        return flattened.length() <= 300 ? flattened : flattened.substring(0, 300) + "…";
    }

    // ---------------------------------------------------------------- pure logic

    /**
     * Digs the extension array out of whatever wrapper the export produced.
     * Burp has used slightly different shapes across versions.
     */
    static JsonArray extractExtensions(JsonElement exported) {
        if (exported == null || exported.isJsonNull()) {
            throw new IllegalArgumentException("empty export");
        }
        if (exported.isJsonArray()) {
            return exported.getAsJsonArray();
        }
        String[][] candidatePaths = {
                {"user_options", "extender", "extensions"},
                {"extender", "extensions"},
                {"extensions"}
        };
        for (String[] candidate : candidatePaths) {
            JsonElement found = Json.path(exported, candidate);
            if (found != null && found.isJsonArray()) {
                return found.getAsJsonArray();
            }
        }
        throw new IllegalArgumentException("no extender.extensions array in the exported configuration");
    }

    /** Builds the payload for {@code importUserOptionsFromJson}. */
    static JsonObject wrapForImport(JsonArray extensions) {
        JsonObject extender = new JsonObject();
        extender.add("extensions", extensions);
        JsonObject userOptions = new JsonObject();
        userOptions.add("extender", extender);
        JsonObject root = new JsonObject();
        root.add("user_options", userOptions);
        return root;
    }

    /**
     * Managed extensions that have a file, are not being uninstalled, and are
     * not already in Burp's list. Pure function; this is the thing worth testing.
     */
    static List<InstalledExtension> missingFrom(JsonArray current, List<InstalledExtension> managed,
                                                InstallPaths paths) {
        Set<String> present = new LinkedHashSet<>();
        for (JsonElement element : current) {
            if (!element.isJsonObject()) {
                continue;
            }
            String file = Json.optString(element.getAsJsonObject(), "extension_file", null);
            if (file != null) {
                present.add(normalise(file));
            }
        }

        List<InstalledExtension> missing = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (InstalledExtension extension : managed) {
            // Something halfway through being uninstalled must not be re-added.
            if (extension.pendingRemoval() || extension.installedPath() == null) {
                continue;
            }
            String file = normalise(extension.installedPath());
            // Never ask for the same file twice in one import, whatever the manifest says.
            if (present.contains(file) || !seen.add(file)) {
                continue;
            }
            missing.add(extension);
        }
        return missing;
    }

    /**
     * Builds entries for extensions Burp does not yet know about.
     *
     * <p>The field set mirrors what Burp writes for a manually added extension,
     * {@code auto_reload} and {@code use_ai} included. The {@code bapp_*} fields
     * are deliberately absent: these are not BApp Store installs.</p>
     */
    static JsonArray entriesFor(List<InstalledExtension> extensions) {
        JsonArray array = new JsonArray();
        for (InstalledExtension extension : extensions) {
            JsonObject entry = new JsonObject();
            entry.addProperty("auto_reload", false);
            entry.addProperty("errors", "ui");
            entry.addProperty("extension_file", normalise(extension.installedPath()));
            entry.addProperty("extension_type", extension.extensionType().burpValue());
            entry.addProperty("loaded", true);
            entry.addProperty("name", extension.displayName());
            entry.addProperty("output", "ui");
            entry.addProperty("use_ai", false);
            array.add(entry);
        }
        return array;
    }

    static Map<String, Integer> countByFile(JsonArray array) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            String file = Json.optString(element.getAsJsonObject(), "extension_file", null);
            if (file != null) {
                counts.merge(normalise(file), 1, Integer::sum);
            }
        }
        return counts;
    }

    /** Canonical absolute form, used everywhere a path is compared. */
    public static String normalise(String file) {
        if (file == null) {
            return null;
        }
        try {
            return Path.of(file).toAbsolutePath().normalize().toString();
        } catch (RuntimeException e) {
            return file;
        }
    }

    // ---------------------------------------------------------------- backups

    private void backup(JsonArray current) {
        try {
            Files.createDirectories(paths.backupsDir());
            Path file = paths.backupsDir().resolve("extender-" + System.currentTimeMillis() + ".json");
            Files.writeString(file, Json.gson().toJson(current), StandardCharsets.UTF_8);
            pruneBackups();
        } catch (IOException e) {
            log.warn("Could not write a backup of Burp's extension list: " + e.getMessage());
        }
    }

    private void pruneBackups() throws IOException {
        try (Stream<Path> files = Files.list(paths.backupsDir())) {
            List<Path> backups = new ArrayList<>(files
                    .filter(path -> path.getFileName().toString().startsWith("extender-"))
                    .toList());
            if (backups.size() <= MAX_BACKUPS) {
                return;
            }
            backups.sort(Comparator.comparing(path -> path.getFileName().toString()));
            for (Path stale : backups.subList(0, backups.size() - MAX_BACKUPS)) {
                Files.deleteIfExists(stale);
            }
        }
    }
}
