package com.creep33.burpcem.core;

import com.creep33.burpcem.burp.BurpExtensionRegistry;
import com.creep33.burpcem.burp.ConfigBridge;
import com.creep33.burpcem.burp.ImportGuard;
import com.creep33.burpcem.burp.InterpreterCheck;
import com.creep33.burpcem.burp.RegistryException;
import com.creep33.burpcem.github.AssetSelector;
import com.creep33.burpcem.github.EtagCache;
import com.creep33.burpcem.github.GitHubClient;
import com.creep33.burpcem.github.GitHubException;
import com.creep33.burpcem.install.InstallOutcome;
import com.creep33.burpcem.install.InstallRequest;
import com.creep33.burpcem.install.Installer;
import com.creep33.burpcem.install.ResolvedTarget;
import com.creep33.burpcem.install.TargetResolver;
import com.creep33.burpcem.install.UninstallOutcome;
import com.creep33.burpcem.install.UpdateChecker;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.Manifest;
import com.creep33.burpcem.model.SourceType;
import com.creep33.burpcem.model.UpdateStatus;
import com.creep33.burpcem.util.BuildInfo;
import com.creep33.burpcem.store.InstallPaths;
import com.creep33.burpcem.store.ManifestStore;
import com.creep33.burpcem.store.PreferenceStore;
import com.creep33.burpcem.store.Settings;
import com.creep33.burpcem.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Wires the pieces together and owns the in-memory view of what is installed.
 *
 * <p>All network and disk work runs on a single background thread. Burp loads
 * extensions serially, so nothing here may block {@code initialize()}.</p>
 *
 * <p><b>Burp's extension list is never written to automatically.</b> Importing
 * an extension list makes Burp reload every extension in it, this one included,
 * so an automatic import at startup re-triggers itself. That produced a runaway
 * loop in practice. Registration now happens only as the direct result of a
 * user action, and only on a first install.</p>
 */
public final class ExtensionManager {

    /** Notified after any change to the installed set. */
    public interface ChangeListener {
        void onChanged();
    }

    private final Settings settings;
    private final InstallPaths paths;
    private final ManifestStore manifestStore;
    private final EtagCache etagCache;
    private final GitHubClient github;
    private final TargetResolver resolver;
    private final ImportGuard importGuard;
    private final BurpExtensionRegistry registry;
    private final Installer installer;
    private final UpdateChecker updateChecker;
    private final InterpreterCheck interpreterCheck;
    private final Log log;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "burpcem-worker");
        thread.setDaemon(true);
        return thread;
    });

    private final List<ChangeListener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, UpdateChecker.Result> lastResults =
            Collections.synchronizedMap(new java.util.HashMap<>());

    private volatile List<InstalledExtension> snapshot = List.of();
    private volatile List<String> unregistered = List.of();
    private volatile List<String> duplicates = List.of();

    /** Normalised paths Burp actually lists. The table reports this, not a flag. */
    private volatile Set<String> registeredPaths = Set.of();

    /** Where Burp loaded this extension from, or {@code null} if it did not say. */
    private volatile String ownJarPath;

    public ExtensionManager(PreferenceStore preferences, ConfigBridge bridge, Log log) {
        this.log = log;
        this.settings = new Settings(preferences);
        this.paths = settings.paths();
        this.manifestStore = new ManifestStore(paths, log);
        this.etagCache = new EtagCache(paths.etagCacheFile(), log);
        this.github = new GitHubClient(settings, etagCache, log);
        this.resolver = new TargetResolver(github);
        this.importGuard = new ImportGuard(paths.cacheDir().resolve("import-guard.json"), log);
        this.registry = new BurpExtensionRegistry(bridge, paths, importGuard, log);
        this.installer = new Installer(github, manifestStore, paths, settings, registry, log);
        this.updateChecker = new UpdateChecker(resolver, github, installer, manifestStore, log);
        this.interpreterCheck = new InterpreterCheck(bridge);
    }

    // ---------------------------------------------------------------- accessors

    public void setOwnJarPath(String path) {
        this.ownJarPath = path;
    }

    public Settings settings() {
        return settings;
    }

    public InstallPaths paths() {
        return paths;
    }

    public GitHubClient github() {
        return github;
    }

    public TargetResolver resolver() {
        return resolver;
    }

    public Installer installer() {
        return installer;
    }

    public BurpExtensionRegistry registry() {
        return registry;
    }

    public ImportGuard importGuard() {
        return importGuard;
    }

    public InterpreterCheck interpreterCheck() {
        return interpreterCheck;
    }

    public Log log() {
        return log;
    }

    public List<InstalledExtension> snapshot() {
        return snapshot;
    }

    /** Managed extensions that are installed but that Burp does not list. */
    public List<String> unregistered() {
        return unregistered;
    }

    /** Managed files Burp lists more than once — the fingerprint of a past loop. */
    public List<String> duplicates() {
        return duplicates;
    }

    public Optional<UpdateChecker.Result> resultFor(String id) {
        return Optional.ofNullable(lastResults.get(id));
    }

    public void addChangeListener(ChangeListener listener) {
        listeners.add(listener);
    }

    /** Runs {@code task} on the single worker thread. */
    public void submit(Runnable task) {
        executor.submit(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.error("Background task failed", e);
            }
        });
    }

    // ---------------------------------------------------------------- lifecycle

    /** Loads the manifest. Fast enough to run during {@code initialize()}. */
    public void loadFromDisk() {
        try {
            paths.createDirectories();
            Manifest manifest = manifestStore.load();
            snapshot = List.copyOf(manifest.extensions());
        } catch (IOException e) {
            log.error("Could not read the extension manifest", e);
            snapshot = List.of();
        }
        fireChanged();
    }

    /**
     * Startup work: verify installed files, look at (but do not touch) Burp's
     * extension list, then optionally check GitHub for newer versions.
     *
     * <p>Read-only with respect to Burp's configuration. Deliberately.</p>
     */
    public void reconcileAndCheck() {
        // An uninstall is interrupted by the very reload it triggers, so the
        // first job on every start is finishing whatever was left half done.
        installer.finishPendingRemovals();

        loadFromDisk();
        List<InstalledExtension> extensions = snapshot;

        List<String> broken = new ArrayList<>();
        for (InstalledExtension extension : extensions) {
            if (!installer.verifyInstalled(extension)) {
                extension.setStatus(UpdateStatus.BROKEN);
                extension.setStatusDetail("Installed file is missing or its SHA-256 no longer matches");
                broken.add(extension.displayName());
            }
        }
        if (!broken.isEmpty()) {
            log.warn("Extensions needing reinstall: " + String.join(", ", broken));
        }

        installer.pruneStaleLiveFiles(extensions);
        inspectBurpList();
        fireChanged();

        if (!extensions.isEmpty() && settings.checkOnStartup()) {
            checkForUpdates();
            applyAutoUpdates();
        }

        // Last, and on purpose: adopting replaces this extension's own entry,
        // which makes Burp reload everything and cuts this thread short. Nothing
        // else would get to run after it.
        adoptSelf();
    }

    // ---------------------------------------------------------------- self-management

    /**
     * Installs this manager from its own GitHub releases and drops the
     * hand-added entry, so that future releases arrive as ordinary updates.
     *
     * <p>This is the one place that writes to Burp's configuration without being
     * asked, so it is hedged: it happens once, only while the running copy is
     * not already the managed one, only if a release at least as new as the
     * running build exists, and only after the download has been verified. If
     * anything fails, the hand-added entry is left exactly as it was.</p>
     */
    public void adoptSelf() {
        Manifest manifest;
        try {
            manifest = manifestStore.load();
        } catch (IOException e) {
            log.warn("Could not read the manifest before self-management: " + e.getMessage());
            return;
        }

        SelfAdoption.Decision decision = SelfAdoption.decide(ownJarPath, paths, manifest,
                settings.selfManage(), settings.selfAdoptRetryAt(), System.currentTimeMillis());
        if (!decision.shouldAdopt()) {
            return;
        }

        try {
            ResolvedTarget target = resolver.resolve(InstallRequest.builder(SelfAdoption.REPO)
                    .displayName("Community Extensions")
                    .autoUpdate(false)
                    .build());

            if (!SelfAdoption.isWorthAdopting(target.version(), BuildInfo.version())) {
                log.info("Not taking over management of this extension: the newest release is "
                        + target.version() + " and this build is " + BuildInfo.version()
                        + ". A locally built copy will not be replaced by an older published one.");
                backOff();
                return;
            }

            log.info("Installing this extension from " + SelfAdoption.REPO.slug() + " " + target.version()
                    + " so that it can update itself from now on.");

            InstalledExtension self = new InstalledExtension();
            self.setId(SelfAdoption.REPO.id());
            self.setOwner(SelfAdoption.REPO.owner());
            self.setRepo(SelfAdoption.REPO.repo());
            self.setDisplayName("Community Extensions");
            self.setSourceType(SourceType.RELEASE_ASSET);
            self.setAssetPattern(AssetSelector.generalizeVersion(target.fileName()));
            // Off, like every other extension. Taking over management means new
            // releases are found and offered, not installed unasked; ticking
            // Auto-update stays the user's decision.
            self.setAutoUpdate(false);
            self.setSelfManaged(true);

            InstallOutcome outcome = installer.adopt(self, target, ownJarPath);
            loadFromDisk();
            inspectBurpList();

            if (outcome.registration() != null
                    && outcome.registration().outcome() == BurpExtensionRegistry.Outcome.REGISTERED) {
                log.info("This extension is now managed from " + SelfAdoption.REPO.slug()
                        + ". Burp is reloading its extensions; the copy at " + ownJarPath
                        + " is no longer referenced and can be deleted.");
            } else {
                log.warn("Installed this extension from its own releases, but Burp's extension list was "
                        + "not updated: "
                        + (outcome.registration() == null ? "no change was attempted"
                                : outcome.registration().message()));
                backOff();
            }
        } catch (Exception e) {
            log.error("Could not take over management of this extension. The copy you added by hand is "
                    + "untouched and still loaded.", e);
            backOff();
        }
    }

    private void backOff() {
        settings.setSelfAdoptRetryAt(System.currentTimeMillis() + SelfAdoption.RETRY_BACKOFF_MILLIS);
    }

    /**
     * Installs updates for extensions the user explicitly opted in for. Anything
     * without the flag is only ever reported.
     */
    public void applyAutoUpdates() {
        for (InstalledExtension extension : snapshot) {
            if (!extension.autoUpdate()) {
                continue;
            }
            UpdateChecker.Result result = lastResults.get(extension.id());
            if (result == null || !result.hasUpdate() || result.target() == null) {
                continue;
            }
            try {
                log.info("Auto-updating " + extension.displayName() + " from "
                        + extension.installedVersion() + " to " + result.latestVersion()
                        + " (auto-update is on for it).");
                update(extension, result.target(), null);
            } catch (Exception e) {
                log.error("Auto-update of " + extension.displayName() + " failed", e);
            }
        }
    }

    /** Reads Burp's extension list without modifying it. */
    public void inspectBurpList() {
        try {
            Set<String> registered = registry.registeredManagedPaths();
            registeredPaths = registered;
            unregistered = snapshot.stream()
                    .filter(extension -> extension.installedPath() != null)
                    .filter(extension -> !registered.contains(
                            BurpExtensionRegistry.normalise(extension.installedPath())))
                    .map(InstalledExtension::displayName)
                    .toList();
            duplicates = registry.findManagedDuplicates();

            if (!duplicates.isEmpty()) {
                log.error("Burp lists some managed extensions more than once. Remove the duplicates under "
                        + "Settings > Extensions:\n  " + String.join("\n  ", duplicates), null);
            }
            if (!unregistered.isEmpty()) {
                log.info("Installed but not listed in Burp: " + String.join(", ", unregistered)
                        + ". Use 'Register with Burp' in the Community Extensions tab.");
            }
        } catch (RegistryException e) {
            log.warn("Could not read Burp's extension list: " + e.getMessage());
            unregistered = List.of();
            duplicates = List.of();
            registeredPaths = null;
        }
    }

    /**
     * Whether Burp's extension list actually points at this extension's file.
     *
     * @return {@code null} when Burp's list could not be read, which is not the
     *         same as "no" and must not be displayed as one
     */
    public Boolean isRegistered(InstalledExtension extension) {
        Set<String> registered = registeredPaths;
        if (registered == null || extension.installedPath() == null) {
            return null;
        }
        return registered.contains(BurpExtensionRegistry.normalise(extension.installedPath()));
    }

    /** Queries GitHub for newer versions and reports; it does not install. */
    public List<UpdateChecker.Result> checkForUpdates() {
        List<InstalledExtension> extensions = snapshot;
        List<UpdateChecker.Result> results = updateChecker.checkAll(extensions);
        for (UpdateChecker.Result result : results) {
            lastResults.put(result.extension().id(), result);
        }
        UpdateChecker.applyToModel(results);
        etagCache.flush();

        List<String> skipped = UpdateChecker.rateLimited(results);
        if (!skipped.isEmpty()) {
            log.warn("Update check incomplete — " + skipped.size() + " of " + results.size()
                    + " extension(s) were not checked because GitHub's rate limit ran out ("
                    + github.lastRateLimit() + "): " + String.join(", ", skipped));
        }

        List<String> updatable = results.stream()
                .filter(UpdateChecker.Result::hasUpdate)
                .map(result -> result.extension().displayName() + " -> " + result.latestVersion())
                .collect(Collectors.toList());
        if (updatable.isEmpty() && skipped.isEmpty()) {
            log.info("Update check finished: everything is current (" + github.lastRateLimit() + ")");
        } else if (!updatable.isEmpty()) {
            log.info("Updates available for " + updatable.size() + " extension(s): "
                    + String.join(", ", updatable)
                    + ". Nothing was installed — review and confirm in the Community Extensions tab.");
        }
        fireChanged();
        return results;
    }

    // ---------------------------------------------------------------- mutations

    public InstallOutcome install(InstallRequest request, ResolvedTarget target,
                                  GitHubClient.ProgressListener listener)
            throws IOException, GitHubException, RegistryException {
        InstallOutcome outcome = installer.install(request, target, listener);
        loadFromDisk();
        inspectBurpList();
        return outcome;
    }

    public InstallOutcome update(InstalledExtension extension, ResolvedTarget target,
                                 GitHubClient.ProgressListener listener)
            throws IOException, GitHubException, RegistryException {
        InstallOutcome outcome = installer.update(extension, target, listener);
        lastResults.remove(extension.id());
        loadFromDisk();
        return outcome;
    }

    /** Removes the entry from Burp, then deletes the files. Aborts if the first step fails. */
    public UninstallOutcome uninstall(String id) throws IOException {
        UninstallOutcome outcome = installer.uninstall(id);
        if (outcome.completed()) {
            lastResults.remove(id);
        }
        loadFromDisk();
        inspectBurpList();
        return outcome;
    }

    public InstalledExtension rollback(String id, String version) throws IOException {
        InstalledExtension result = installer.rollback(id, version);
        lastResults.remove(id);
        loadFromDisk();
        return result;
    }

    /** Explicit user action: add anything installed that Burp does not list. */
    public BurpExtensionRegistry.Report registerMissing() throws RegistryException {
        BurpExtensionRegistry.Report report = registry.registerMissing(snapshot);
        inspectBurpList();
        fireChanged();
        return report;
    }

    /** Persists a per-extension flag change. Never touches Burp's list. */
    public void updateEntry(String id, java.util.function.Consumer<InstalledExtension> mutation) {
        try {
            manifestStore.mutate(current -> current.byId(id).ifPresent(mutation));
            loadFromDisk();
        } catch (IOException e) {
            log.error("Could not update " + id, e);
        }
    }

    /**
     * Stops the worker.
     *
     * <p>Asks first and only interrupts as a last resort: this is called when
     * Burp unloads the extension, which happens immediately after any change to
     * Burp's extension list — that is, while a worker task may be halfway
     * through deleting files. Interrupting there closes NIO channels underneath
     * it. Anything that still gets cut short is finished at the next start by
     * {@code Installer.finishPendingRemovals}.</p>
     */
    public void shutdown() {
        etagCache.flush();
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("A background task did not finish in time and was interrupted.");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void fireChanged() {
        for (ChangeListener listener : listeners) {
            try {
                listener.onChanged();
            } catch (RuntimeException e) {
                log.error("A UI listener failed", e);
            }
        }
    }
}
