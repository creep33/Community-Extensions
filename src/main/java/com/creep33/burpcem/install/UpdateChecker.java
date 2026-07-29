package com.creep33.burpcem.install;

import com.creep33.burpcem.github.AssetSelector;
import com.creep33.burpcem.github.GitHubClient;
import com.creep33.burpcem.github.GitHubException;
import com.creep33.burpcem.github.RateLimitInfo;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.SourceType;
import com.creep33.burpcem.model.UpdateStatus;
import com.creep33.burpcem.store.ManifestStore;
import com.creep33.burpcem.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Works out which installed extensions have a newer version available.
 *
 * <p>It never installs anything. A result is a statement about the remote
 * state; acting on it is the user's decision.</p>
 */
public final class UpdateChecker {

    /** Outcome for one extension. */
    public static final class Result {
        private final InstalledExtension extension;
        private final UpdateStatus status;
        private final String latestVersion;
        private final String detail;
        private final ResolvedTarget target;

        Result(InstalledExtension extension, UpdateStatus status, String latestVersion,
               String detail, ResolvedTarget target) {
            this.extension = extension;
            this.status = status;
            this.latestVersion = latestVersion;
            this.detail = detail;
            this.target = target;
        }

        public InstalledExtension extension() {
            return extension;
        }

        public UpdateStatus status() {
            return status;
        }

        public String latestVersion() {
            return latestVersion;
        }

        public String detail() {
            return detail;
        }

        /** The resolved download, when one was determined. May be {@code null}. */
        public ResolvedTarget target() {
            return target;
        }

        public boolean hasUpdate() {
            return status == UpdateStatus.UPDATE_AVAILABLE;
        }
    }

    private final TargetResolver resolver;
    private final GitHubClient github;
    private final Installer installer;
    private final ManifestStore manifestStore;
    private final Log log;

    public UpdateChecker(TargetResolver resolver, GitHubClient github, Installer installer,
                         ManifestStore manifestStore, Log log) {
        this.resolver = resolver;
        this.github = github;
        this.installer = installer;
        this.manifestStore = manifestStore;
        this.log = log;
    }

    /**
     * Checks every extension in order, stopping early if the GitHub rate limit
     * runs low so the remaining budget is left for the user's own actions.
     */
    public List<Result> checkAll(List<InstalledExtension> extensions) {
        List<Result> results = new ArrayList<>();
        boolean rateLimited = false;

        for (InstalledExtension extension : extensions) {
            if (rateLimited) {
                results.add(new Result(extension, UpdateStatus.RATE_LIMITED, extension.latestKnownVersion(),
                        "Not checked: GitHub's rate limit ran out before reaching this one.", null));
                continue;
            }
            Result result = check(extension);
            results.add(result);

            RateLimitInfo limit = github.lastRateLimit();
            if (result.status() == UpdateStatus.RATE_LIMITED || limit.isLow()) {
                rateLimited = true;
                log.warn("Stopping the update check early: " + limit
                        + ". Add a personal access token in Settings to raise the limit.");
            }
        }

        persist(results);
        return results;
    }

    /** Checks a single extension. Never throws; failures become an ERROR result. */
    public Result check(InstalledExtension extension) {
        if (!installer.verifyInstalled(extension)) {
            return new Result(extension, UpdateStatus.BROKEN, extension.latestKnownVersion(),
                    "The installed file is missing or no longer matches its recorded SHA-256. "
                            + "Reinstall to restore it.", null);
        }
        if (extension.isPinned()) {
            return new Result(extension, UpdateStatus.PINNED, extension.installedVersion(),
                    "Pinned to " + extension.pinnedVersion() + "; not checking for updates", null);
        }

        try {
            ResolvedTarget target = resolver.resolveLatest(extension);
            String latest = target.version();

            if (latest != null && latest.equals(extension.installedVersion())) {
                String tamper = detectAssetChange(extension, target);
                if (tamper != null) {
                    return new Result(extension, UpdateStatus.ASSET_CHANGED, latest, tamper, target);
                }
                return new Result(extension, UpdateStatus.OK, latest, null, target);
            }
            return new Result(extension, UpdateStatus.UPDATE_AVAILABLE, latest,
                    "Installed " + extension.installedVersion() + ", available " + latest, target);

        } catch (AssetSelector.AmbiguousAssetException e) {
            return new Result(extension, UpdateStatus.ERROR, extension.latestKnownVersion(),
                    "The latest release has several candidate jars. Reinstall to choose which one to track.", null);
        } catch (GitHubException e) {
            // A rate-limited check has not found anything out. Saying so is the
            // whole point; folding it into a generic error loses that.
            UpdateStatus status = e.isRateLimited() ? UpdateStatus.RATE_LIMITED : UpdateStatus.ERROR;
            return new Result(extension, status, extension.latestKnownVersion(), e.getMessage(), null);
        }
    }

    /**
     * Copies what a check found onto the objects the UI is showing.
     *
     * <p>{@link #persist} writes to a manifest freshly loaded from disk, which
     * is a different set of objects from the in-memory snapshot the table
     * renders. Everything a result carries has to be applied here too, or the
     * table shows some of the answer and not the rest — the status changing to
     * "Update available" while the Latest column stays on the old value.</p>
     */
    public static void applyToModel(List<Result> results) {
        for (Result result : results) {
            InstalledExtension extension = result.extension();
            extension.setStatus(result.status());
            extension.setStatusDetail(result.detail());
            if (result.latestVersion() != null) {
                extension.setLatestKnownVersion(result.latestVersion());
            }
        }
    }

    /** Extensions in {@code results} whose check never ran because of the rate limit. */
    public static List<String> rateLimited(List<Result> results) {
        return results.stream()
                .filter(result -> result.status() == UpdateStatus.RATE_LIMITED)
                .map(result -> result.extension().displayName())
                .toList();
    }

    /**
     * Same tag, different bytes. For repository files the commit SHA settles it
     * outright; for release assets only the published size is available without
     * downloading, so this is a heuristic and is worded as one.
     */
    private String detectAssetChange(InstalledExtension extension, ResolvedTarget target) {
        if (extension.sourceType() == SourceType.REPO_FILE) {
            if (extension.installedRef() != null && target.ref() != null
                    && !extension.installedRef().equals(target.ref())) {
                return "The tracked branch moved to commit " + TargetResolver.shortSha(target.ref())
                        + " but the installed file is from " + TargetResolver.shortSha(extension.installedRef()) + ".";
            }
            return null;
        }
        long installedSize = extension.installedAssetSize();
        long remoteSize = target.expectedSize();
        if (installedSize > 0 && remoteSize > 0 && installedSize != remoteSize) {
            return "Release " + target.version() + " still carries the same tag, but its asset changed size ("
                    + installedSize + " to " + remoteSize + " bytes). A re-uploaded asset under an unchanged tag "
                    + "is worth inspecting before you install it.";
        }
        return null;
    }

    private void persist(List<Result> results) {
        try {
            manifestStore.mutate(manifest -> {
                for (Result result : results) {
                    manifest.byId(result.extension().id()).ifPresent(stored -> {
                        stored.setLastCheckedAt(ManifestStore.now());
                        if (result.latestVersion() != null) {
                            stored.setLatestKnownVersion(result.latestVersion());
                        }
                    });
                }
            });
        } catch (IOException e) {
            log.warn("Could not record the update check in the manifest: " + e.getMessage());
        }
    }
}
