package com.creep33.burpcem.install;

import com.creep33.burpcem.burp.BurpExtensionRegistry;
import com.creep33.burpcem.burp.RegistryException;
import com.creep33.burpcem.github.GitHubClient;
import com.creep33.burpcem.github.GitHubException;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.Manifest;
import com.creep33.burpcem.model.RepoRef;
import com.creep33.burpcem.store.InstallPaths;
import com.creep33.burpcem.store.ManifestStore;
import com.creep33.burpcem.store.Settings;
import com.creep33.burpcem.util.Log;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Downloads, verifies and installs extension files.
 *
 * <p>Every version of an extension is written to the same path —
 * {@link InstallPaths#currentFile} — with the downloaded original kept in an
 * archive directory beside it. That is not a tidiness choice: Burp's
 * configuration import can only add entries to the extension list, never remove
 * them, so an extension has to be registered once and then stay at that path
 * forever. Updates and rollbacks swap the bytes; Burp's list is never touched
 * again.</p>
 *
 * <p>Nothing here decides <em>whether</em> to install: every caller is expected
 * to have obtained explicit confirmation from the user first.</p>
 */
public final class Installer {

    private final GitHubClient github;
    private final ManifestStore manifestStore;
    private final InstallPaths paths;
    private final Settings settings;
    private final BurpExtensionRegistry registry;
    private final Log log;

    public Installer(GitHubClient github, ManifestStore manifestStore, InstallPaths paths,
                     Settings settings, BurpExtensionRegistry registry, Log log) {
        this.github = github;
        this.manifestStore = manifestStore;
        this.paths = paths;
        this.settings = settings;
        this.registry = registry;
        this.log = log;
    }

    // ---------------------------------------------------------------- install

    /** First-time install of a repository. */
    public InstallOutcome install(InstallRequest request, ResolvedTarget target,
                                  GitHubClient.ProgressListener listener)
            throws IOException, GitHubException, RegistryException {
        RepoRef repo = request.repo();
        InstalledExtension extension = new InstalledExtension();
        extension.setId(repo.id());
        extension.setOwner(repo.owner());
        extension.setRepo(repo.repo());
        extension.setDisplayName(request.displayName());
        extension.setSourceType(request.sourceType());
        extension.setAssetPattern(request.assetPattern());
        extension.setRepoFilePath(request.filePath());
        extension.setTrackedBranch(request.branch());
        extension.setIncludePrereleases(request.includePrereleases());
        extension.setPinnedVersion(request.pinnedVersion());
        extension.setAutoUpdate(request.autoUpdate());
        return placeAndRegister(extension, target, listener, true);
    }

    /** Moves an installed extension onto a different version. */
    public InstallOutcome update(InstalledExtension existing, ResolvedTarget target,
                                 GitHubClient.ProgressListener listener)
            throws IOException, GitHubException, RegistryException {
        return placeAndRegister(existing, target, listener, false);
    }

    /**
     * Installs this manager from its own releases and swaps Burp over to it.
     *
     * <p>The download and its verification happen first; only then is Burp's
     * list touched, and the hand-added entry is dropped in the <em>same</em>
     * write that adds the managed one. Two writes would reload Burp twice and
     * the cooldown would block the second, leaving the manager registered twice
     * or not at all.</p>
     *
     * @param handAddedPath the entry to drop, i.e. where Burp loaded this
     *                      extension from before now
     */
    public InstallOutcome adopt(InstalledExtension self, ResolvedTarget target, String handAddedPath)
            throws IOException, GitHubException, RegistryException {
        self.setSelfManaged(true);
        paths.createDirectories();

        Path staging = paths.cacheDir().resolve(self.id())
                .resolve(target.version() + "-" + sanitizeFileName(target.fileName()) + ".part");
        Files.createDirectories(staging.getParent());

        GitHubClient.DownloadResult download =
                github.download(target.downloadUrl(), staging, settings.maxDownloadBytes(), null);
        try {
            FileValidation.verify(staging, target.type());

            Path archiveDir = paths.versionDir(self.id(), target.version());
            Files.createDirectories(archiveDir);
            Path archived = archiveDir.resolve(sanitizeFileName(target.fileName()));
            Files.copy(staging, archived, StandardCopyOption.REPLACE_EXISTING);

            Path live = paths.versionedLiveFile(self.id(), target.version(), target.type().fileSuffix());
            Files.createDirectories(live.getParent());
            Files.copy(archived, live, StandardCopyOption.REPLACE_EXISTING);

            self.setInstalledVersion(target.version());
            self.setInstalledRef(target.ref());
            self.setInstalledPath(live.toAbsolutePath().normalize().toString());
            self.setSha256(download.sha256());
            self.setInstalledAssetSize(target.expectedSize());
            self.setExtensionType(target.type());
            self.setInstalledAt(ManifestStore.now());
            self.setLastCheckedAt(ManifestStore.now());
            self.setLatestKnownVersion(target.version());

            Manifest manifest = manifestStore.mutate(current -> current.put(self));
            log.info("Installed " + self.displayName() + " " + target.version()
                    + " (sha256 " + download.sha256() + ") at " + live);

            BurpExtensionRegistry.Report report = registry.apply(
                    handAddedPath == null ? List.of() : List.of(handAddedPath),
                    manifest.extensions());
            return new InstallOutcome(self, report, true);
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    private InstallOutcome placeAndRegister(InstalledExtension extension, ResolvedTarget target,
                                            GitHubClient.ProgressListener listener, boolean firstInstall)
            throws IOException, GitHubException, RegistryException {
        paths.createDirectories();

        Path staging = paths.cacheDir()
                .resolve(extension.id())
                .resolve(target.version() + "-" + sanitizeFileName(target.fileName()) + ".part");
        Files.createDirectories(staging.getParent());

        log.info("Downloading " + extension.id() + " " + target.version() + " from " + target.downloadUrl());
        GitHubClient.DownloadResult download =
                github.download(target.downloadUrl(), staging, settings.maxDownloadBytes(), listener);

        try {
            // Keep the download under its own version, then publish it at the
            // stable path Burp knows about.
            Path archiveDir = paths.versionDir(extension.id(), target.version());
            Files.createDirectories(archiveDir);
            Path archived = archiveDir.resolve(sanitizeFileName(target.fileName()));
            Files.copy(staging, archived, StandardCopyOption.REPLACE_EXISTING);

            List<String> warnings = new ArrayList<>();
            Path live;
            if (target.isArchive()) {
                live = publishArchive(archived, extension, target);
                warnings.addAll(inspectTree(paths.currentDir(extension.id()), extension));
            } else {
                FileValidation.verify(staging, target.type());
                live = extension.selfManaged()
                        ? paths.versionedLiveFile(extension.id(), target.version(),
                                target.type().fileSuffix())
                        : paths.currentFile(extension.id(), target.type().fileSuffix());
                Files.createDirectories(live.getParent());
                publish(archived, live, extension);
            }
            extension.setArchiveInstall(target.isArchive());

            String previousPath = extension.installedPath();
            String previousVersion = extension.installedVersion();
            extension.setInstalledVersion(target.version());
            extension.setInstalledRef(target.ref());
            extension.setInstalledPath(live.toAbsolutePath().normalize().toString());
            extension.setSha256(download.sha256());
            extension.setInstalledAssetSize(target.expectedSize());
            extension.setExtensionType(target.type());
            extension.setInstalledAt(ManifestStore.now());
            extension.setLastCheckedAt(ManifestStore.now());
            extension.setLatestKnownVersion(target.version());
            if (previousVersion != null && !previousVersion.equals(target.version())) {
                Set<String> retained = new LinkedHashSet<>(extension.retainedVersions());
                retained.add(previousVersion);
                extension.setRetainedVersions(new ArrayList<>(retained));
            }

            Manifest manifest = manifestStore.mutate(current -> current.put(extension));
            log.info("Installed " + extension.displayName() + " " + target.version()
                    + " (sha256 " + download.sha256() + ", " + download.bytes() + " bytes) at " + live);

            pruneOldVersions(extension);

            // An update normally reuses the same path, so Burp's list needs no
            // change at all. It only does when the path moved — which happens
            // when an extension switches between a single file and a repository
            // tree, or its entry point is renamed upstream.
            boolean pathChanged = previousPath != null
                    && !previousPath.equals(extension.installedPath());
            BurpExtensionRegistry.Report report = null;
            if (firstInstall || pathChanged) {
                report = registry.apply(
                        pathChanged ? List.of(previousPath) : List.of(),
                        manifest.extensions());
            }
            warnings.forEach(log::warn);
            return new InstallOutcome(extension, report, firstInstall, warnings);
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    /**
     * Copies the archived file over the live path. On Windows a jar Burp has
     * loaded cannot be replaced, so that case is reported as itself rather than
     * left half-applied.
     */
    private void publish(Path source, Path live, InstalledExtension extension) throws IOException {
        try {
            Files.copy(source, live, StandardCopyOption.REPLACE_EXISTING);
        } catch (FileSystemException e) {
            throw new FileLockedException(
                    "Could not replace " + live + " because it is in use. Burp holds an extension's file "
                            + "open while it is loaded. Untick " + extension.displayName()
                            + " under Settings > Extensions, then run this again. "
                            + "The downloaded version is kept and will be reused, so there is no second download.",
                    e);
        }
    }

    /**
     * Replaces the live directory with the repository tree from {@code zip}.
     *
     * @return the path of the entry point Burp should be pointed at
     */
    private Path publishArchive(Path zip, InstalledExtension extension, ResolvedTarget target)
            throws IOException {
        Path live = paths.currentDir(extension.id());
        Path staged = live.resolveSibling("current.new");

        deleteRecursively(staged);
        ArchiveExtractor.extract(zip, staged, settings.maxDownloadBytes());

        Path entry = staged.resolve(target.archiveEntryPath()).normalize();
        if (!entry.startsWith(staged.toAbsolutePath().normalize()) || !Files.isRegularFile(entry)) {
            deleteRecursively(staged);
            throw new IOException("The archive does not contain " + target.archiveEntryPath()
                    + ". The file may have been moved or renamed in the repository.");
        }
        FileValidation.verify(entry, target.type());

        try {
            deleteRecursively(live);
        } catch (FileSystemException e) {
            deleteRecursively(staged);
            throw new FileLockedException(
                    "Could not replace " + live + " because Burp still has a file in it open. Untick "
                            + extension.displayName() + " under Settings > Extensions, then run this again. "
                            + "The download is kept and will be reused.", e);
        }
        Files.move(staged, live);

        return live.resolve(target.archiveEntryPath()).normalize();
    }

    /**
     * Looks at what was just extracted for things that will stop the extension
     * working, and that the manager cannot fix on the user's behalf.
     *
     * <p>The big one is submodules: a GitHub source archive never contains
     * submodule content, so a repository that expects {@code git clone
     * --recursive} arrives incomplete. Installing something that cannot possibly
     * load, and saying nothing, is the failure this whole exercise keeps
     * teaching.</p>
     */
    private List<String> inspectTree(Path tree, InstalledExtension extension) {
        List<String> warnings = new ArrayList<>();

        Path gitmodules = tree.resolve(".gitmodules");
        if (Files.isRegularFile(gitmodules)) {
            String names = readSubmoduleNames(gitmodules);
            warnings.add(extension.displayName() + " uses git submodules"
                    + (names.isEmpty() ? "" : " (" + names + ")")
                    + ", and GitHub's source archives never include their contents. The extension is "
                    + "installed but incomplete, and will most likely fail to load. Its README will say "
                    + "whether it needs 'git clone --recursive'; if so, install it by hand.");
        }

        for (String manifestName : List.of("Gemfile", "requirements.txt", "setup.py", "pyproject.toml")) {
            if (Files.isRegularFile(tree.resolve(manifestName))) {
                warnings.add(extension.displayName() + " ships a " + manifestName
                        + ", so it probably depends on libraries that are not in the repository. "
                        + "This manager does not install dependencies — check the project's README.");
                break;
            }
        }
        return warnings;
    }

    private String readSubmoduleNames(Path gitmodules) {
        try {
            List<String> paths = new ArrayList<>();
            for (String line : Files.readAllLines(gitmodules, java.nio.charset.StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("path")) {
                    int equals = trimmed.indexOf('=');
                    if (equals >= 0) {
                        paths.add(trimmed.substring(equals + 1).trim());
                    }
                }
            }
            return String.join(", ", paths);
        } catch (IOException e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- removal

    /**
     * Removes the extension from Burp's list first, then deletes the files.
     *
     * <p>That order matters: if the entry cannot be removed, nothing is deleted.
     * Deleting the files while Burp still points at them would leave the user
     * with an extension list that errors at every start — worse than not having
     * uninstalled at all.</p>
     */
    public UninstallOutcome uninstall(String id) throws IOException {
        InstalledExtension extension = manifestStore.load().byId(id).orElse(null);
        if (extension == null) {
            return UninstallOutcome.done("Nothing to remove.");
        }

        // Written before anything is touched. Removing the entry from Burp makes
        // Burp reload every extension, which unloads this one and interrupts the
        // thread running this method — so the intent has to survive on disk.
        manifestStore.mutate(current ->
                current.byId(id).ifPresent(stored -> stored.setPendingRemoval(true)));

        String note = "";
        if (extension.installedPath() != null) {
            BurpExtensionRegistry.Report report;
            try {
                report = registry.deregister(List.of(extension.installedPath()));
            } catch (RegistryException e) {
                clearPendingRemoval(id);
                return UninstallOutcome.aborted("Could not read Burp's extension list, so nothing was "
                        + "deleted and " + extension.displayName() + " is still installed.\n\n"
                        + describe(e));
            }
            switch (report.outcome()) {
                case REGISTERED:
                    note = "Removed from Burp's extension list ("
                            + report.totalBefore() + " -> " + report.totalAfter() + " entries). "
                            + "Burp reloads its extensions when the list changes.\n\n";
                    break;
                case NO_CHANGE:
                    note = "Burp did not have an entry for it.\n\n";
                    break;
                default:
                    // Refused or verified-wrong: leave everything exactly as it is.
                    clearPendingRemoval(id);
                    return UninstallOutcome.aborted("Nothing was deleted and " + extension.displayName()
                            + " is still installed, because Burp's extension list could not be "
                            + "updated:\n\n" + report.message());
            }
        }

        finishRemoval(id);
        log.info("Uninstalled " + id);
        return UninstallOutcome.done(note + "Deleted the downloaded files for "
                + extension.displayName() + ".");
    }

    /**
     * Completes any uninstall that was cut short. Called at startup, because the
     * thing that cuts it short is Burp reloading this extension.
     *
     * @return the display names of the extensions that were finally removed
     */
    public List<String> finishPendingRemovals() {
        List<String> finished = new ArrayList<>();
        try {
            for (InstalledExtension extension : manifestStore.load().extensions()) {
                if (!extension.pendingRemoval()) {
                    continue;
                }
                try {
                    finishRemoval(extension.id());
                    finished.add(extension.displayName());
                } catch (IOException e) {
                    log.warn("Could not finish removing " + extension.id() + ": " + describe(e));
                }
            }
        } catch (IOException e) {
            log.warn("Could not check for unfinished uninstalls: " + describe(e));
        }
        if (!finished.isEmpty()) {
            log.info("Finished uninstalling " + String.join(", ", finished)
                    + " (interrupted by Burp reloading its extensions).");
        }
        return finished;
    }

    private void finishRemoval(String id) throws IOException {
        deleteRecursively(paths.extensionDir(id));
        deleteRecursively(paths.cacheDir().resolve(id));
        manifestStore.mutate(current -> current.remove(id));
    }

    private void clearPendingRemoval(String id) {
        try {
            manifestStore.mutate(current ->
                    current.byId(id).ifPresent(stored -> stored.setPendingRemoval(false)));
        } catch (IOException e) {
            log.warn("Could not clear the pending-removal flag on " + id + ": " + describe(e));
        }
    }

    /**
     * Some exceptions carry no message — {@code ClosedByInterruptException},
     * thrown when Burp unloads this extension mid-operation, is one — and a
     * dialog reading "null" tells the user nothing.
     */
    public static String describe(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        String message = error.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }
        if (error instanceof java.nio.channels.ClosedByInterruptException) {
            return "the operation was interrupted, most likely because Burp reloaded its extensions. "
                    + "It will be finished the next time this extension loads.";
        }
        return error.getClass().getSimpleName();
    }

    /** Restores an archived version over the live file. Burp's list is untouched. */
    public InstalledExtension rollback(String id, String version) throws IOException {
        Manifest manifest = manifestStore.load();
        InstalledExtension extension = manifest.byId(id)
                .orElseThrow(() -> new IOException("No installed extension with id " + id));

        Path archived = findArchivedFile(paths.versionDir(id, version));
        if (archived == null) {
            throw new IOException("Version " + version + " of " + id + " is no longer on disk");
        }

        Path live;
        if (extension.archiveInstall()) {
            ResolvedTarget target = new ResolvedTarget(version, version, null,
                    archived.getFileName().toString(), extension.extensionType(), null, -1,
                    extension.repoFilePath());
            live = publishArchive(archived, extension, target);
        } else {
            live = paths.currentFile(id, extension.extensionType().fileSuffix());
            Files.createDirectories(live.getParent());
            publish(archived, live, extension);
        }

        String previous = extension.installedVersion();
        extension.setInstalledVersion(version);
        extension.setInstalledPath(live.toAbsolutePath().normalize().toString());
        extension.setSha256(Sha256.of(archived));
        extension.setInstalledAt(ManifestStore.now());
        if (previous != null && !previous.equals(version)) {
            Set<String> retained = new LinkedHashSet<>(extension.retainedVersions());
            retained.add(previous);
            retained.remove(version);
            extension.setRetainedVersions(new ArrayList<>(retained));
        }

        manifestStore.mutate(current -> current.put(extension));
        log.info("Rolled " + extension.displayName() + " back to " + version);
        return extension;
    }

    // ---------------------------------------------------------------- integrity

    /**
     * Confirms the live file is present and still hashes to what the manifest
     * recorded.
     */
    public boolean verifyInstalled(InstalledExtension extension) {
        String path = extension.installedPath();
        if (path == null) {
            return false;
        }
        Path file = Path.of(path);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        if (extension.archiveInstall()) {
            // The recorded hash belongs to the downloaded archive, not to any
            // one file in the extracted tree, so presence is all that can be
            // checked here without re-hashing a whole directory.
            return true;
        }
        if (extension.sha256() == null || extension.sha256().isBlank()) {
            return true;
        }
        try {
            return Sha256.matches(extension.sha256(), Sha256.of(file));
        } catch (IOException e) {
            log.warn("Could not hash " + file + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Deletes superseded live files left behind by a self-update.
     *
     * <p>Only the self-managed entry produces them: its live file is versioned,
     * so the previous one lingers. It is usually still open by Burp at the
     * moment of the update, which is exactly why this runs at startup instead —
     * and why a failure to delete is not worth reporting.</p>
     */
    public void pruneStaleLiveFiles(List<InstalledExtension> extensions) {
        for (InstalledExtension extension : extensions) {
            if (!extension.selfManaged() || extension.installedPath() == null) {
                continue;
            }
            Path live = Path.of(extension.installedPath()).toAbsolutePath().normalize();
            Path dir = paths.currentDir(extension.id());
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> children = Files.list(dir)) {
                for (Path child : children.filter(Files::isRegularFile).toList()) {
                    if (child.toAbsolutePath().normalize().equals(live)) {
                        continue;
                    }
                    try {
                        Files.deleteIfExists(child);
                        log.info("Removed superseded copy of this extension: " + child.getFileName());
                    } catch (IOException stillOpen) {
                        // Burp had it open; the next start will get it.
                    }
                }
            } catch (IOException e) {
                log.warn("Could not tidy up old copies of " + extension.id() + ": " + describe(e));
            }
        }
    }

    /** Archived versions of an extension, newest first. */
    public List<String> availableVersions(String id) {
        Path dir = paths.versionsDir(id);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.filter(Files::isDirectory)
                    .map(path -> path.getFileName().toString())
                    .sorted(Comparator.reverseOrder())
                    .toList();
        } catch (IOException e) {
            log.warn("Could not list versions of " + id + ": " + e.getMessage());
            return List.of();
        }
    }

    // ---------------------------------------------------------------- internals

    /** Keeps the current version plus the most recent retained ones. */
    private void pruneOldVersions(InstalledExtension extension) {
        int keep = settings.retainedVersions();
        Path dir = paths.versionsDir(extension.id());
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<String> retained = new ArrayList<>(extension.retainedVersions());
        List<String> keepSet = new ArrayList<>();
        keepSet.add(extension.installedVersion());
        for (int i = retained.size() - 1; i >= 0 && keepSet.size() < keep; i--) {
            String version = retained.get(i);
            if (!keepSet.contains(version)) {
                keepSet.add(version);
            }
        }

        try (Stream<Path> children = Files.list(dir)) {
            for (Path child : children.filter(Files::isDirectory).toList()) {
                String version = child.getFileName().toString();
                if (!keepSet.contains(version)) {
                    deleteRecursively(child);
                    retained.remove(version);
                }
            }
        } catch (IOException e) {
            log.warn("Could not prune old versions of " + extension.id() + ": " + e.getMessage());
        }
        retained.retainAll(keepSet);
        extension.setRetainedVersions(retained);
    }

    private static Path findArchivedFile(Path versionDir) throws IOException {
        if (!Files.isDirectory(versionDir)) {
            return null;
        }
        try (Stream<Path> children = Files.list(versionDir)) {
            return children.filter(Files::isRegularFile).findFirst().orElse(null);
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** Guards against an asset name that tries to escape the version directory. */
    static String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "extension.jar";
        }
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[\\p{Cntrl}:*?\"<>|]", "_");
        if (base.isBlank() || base.equals(".") || base.equals("..")) {
            return "extension.jar";
        }
        return base;
    }
}
