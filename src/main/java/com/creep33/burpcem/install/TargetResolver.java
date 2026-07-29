package com.creep33.burpcem.install;

import com.creep33.burpcem.github.AssetSelector;
import com.creep33.burpcem.github.GitHubClient;
import com.creep33.burpcem.github.GitHubException;
import com.creep33.burpcem.model.AssetInfo;
import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.ReleaseInfo;
import com.creep33.burpcem.model.RepoRef;
import com.creep33.burpcem.model.SourceType;

import java.util.List;
import java.util.Optional;

/** Turns a repository reference into the exact file that should be downloaded. */
public final class TargetResolver {

    private final GitHubClient github;

    public TargetResolver(GitHubClient github) {
        this.github = github;
    }

    /** Resolves a first-time install. */
    public ResolvedTarget resolve(InstallRequest request)
            throws GitHubException, AssetSelector.AmbiguousAssetException {
        if (request.sourceType() == SourceType.RELEASE_ASSET) {
            ReleaseInfo release = pickRelease(request.repo(), request.pinnedVersion(), request.includePrereleases());
            return fromRelease(release, request.assetPattern());
        }
        return fromRepoFile(request.repo(), request.branch(), request.filePath());
    }

    /** Resolves what an already-installed extension should move to. */
    public ResolvedTarget resolveLatest(InstalledExtension extension)
            throws GitHubException, AssetSelector.AmbiguousAssetException {
        RepoRef repo = extension.repoRef();
        if (extension.sourceType() == SourceType.RELEASE_ASSET) {
            ReleaseInfo release = pickRelease(repo, extension.pinnedVersion(), extension.includePrereleases());
            return fromRelease(release, extension.assetPattern());
        }
        return fromRepoFile(repo, extension.trackedBranch(), extension.repoFilePath());
    }

    /** Resolves a specific release tag, used by "install this version". */
    public ResolvedTarget resolveVersion(InstalledExtension extension, String tag)
            throws GitHubException, AssetSelector.AmbiguousAssetException {
        if (extension.sourceType() != SourceType.RELEASE_ASSET) {
            throw new GitHubException("Only release-based extensions can be moved to a specific tag");
        }
        ReleaseInfo release = pickRelease(extension.repoRef(), tag, true);
        return fromRelease(release, extension.assetPattern());
    }

    private ReleaseInfo pickRelease(RepoRef repo, String pinnedVersion, boolean includePrereleases)
            throws GitHubException {
        if (pinnedVersion != null && !pinnedVersion.isBlank()) {
            List<ReleaseInfo> releases = github.listReleases(repo, 100);
            return releases.stream()
                    .filter(release -> pinnedVersion.equals(release.tagName()))
                    .findFirst()
                    .orElseThrow(() -> new GitHubException(
                            "Release " + pinnedVersion + " no longer exists in " + repo.slug()));
        }
        Optional<ReleaseInfo> latest = github.latestRelease(repo, includePrereleases);
        return latest.orElseThrow(() -> new GitHubException(repo.slug()
                + " has no published releases"
                + (includePrereleases ? "" : " (enable prereleases if the project only publishes those)")
                + ". If the extension is a script in the repository, add it as a repository file instead."));
    }

    private ResolvedTarget fromRelease(ReleaseInfo release, String assetPattern)
            throws GitHubException, AssetSelector.AmbiguousAssetException {
        AssetInfo asset = AssetSelector.select(release, assetPattern);
        return new ResolvedTarget(
                release.tagName(),
                release.tagName(),
                asset.downloadUrl(),
                asset.name(),
                ExtensionType.fromFileName(asset.name()),
                release,
                asset.size());
    }

    private ResolvedTarget fromRepoFile(RepoRef repo, String branch, String filePath) throws GitHubException {
        if (filePath == null || filePath.isBlank()) {
            throw new GitHubException("No file path recorded for " + repo.slug());
        }
        String effectiveBranch = (branch == null || branch.isBlank()) ? github.defaultBranch(repo) : branch;
        String sha = github.latestCommitSha(repo, effectiveBranch);
        String fileName = filePath.substring(filePath.lastIndexOf('/') + 1);
        ExtensionType type = ExtensionType.fromFileName(fileName);

        // Everything is fetched by commit SHA rather than branch name, so the
        // bytes match the version recorded in the manifest even if the branch
        // moves mid-install.
        if (type.needsInterpreter()) {
            // A Python or Ruby extension imports modules from its own directory.
            // Fetching the entry point alone gives an extension that cannot
            // import anything, so the whole tree comes down.
            return new ResolvedTarget(
                    shortSha(sha),
                    sha,
                    github.repoArchiveUrl(repo, sha),
                    repo.repo() + "-" + shortSha(sha) + ".zip",
                    type,
                    null,
                    -1,
                    filePath);
        }
        return new ResolvedTarget(
                shortSha(sha),
                sha,
                github.rawFileUrl(repo, sha, filePath),
                fileName,
                type,
                null,
                -1);
    }

    static String shortSha(String sha) {
        return sha == null ? null : sha.substring(0, Math.min(7, sha.length()));
    }
}
