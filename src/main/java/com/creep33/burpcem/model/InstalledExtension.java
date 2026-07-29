package com.creep33.burpcem.model;

import java.util.ArrayList;
import java.util.List;

/**
 * One entry of the on-disk manifest. Mutable by design: this is the record the
 * installer and the update checker keep in sync.
 *
 * <p>Field names are part of the persisted JSON schema — renaming one is a
 * schema change and needs a migration in {@code ManifestStore}.</p>
 */
public final class InstalledExtension {

    private String id;
    private String owner;
    private String repo;
    private String displayName;

    private SourceType sourceType = SourceType.RELEASE_ASSET;
    private String assetPattern;
    private String repoFilePath;
    private String trackedBranch;
    private boolean includePrereleases;
    private String pinnedVersion;

    private String installedVersion;
    private String installedRef;
    private String installedPath;
    private String sha256;

    /**
     * Size of the release asset at install time, in bytes, or -1 when unknown.
     * Used as a cheap signal that an asset was re-uploaded under an unchanged
     * tag; it cannot catch a replacement of identical length.
     */
    private long installedAssetSize = -1;

    private ExtensionType extensionType = ExtensionType.JAVA;

    private String installedAt;
    private String lastCheckedAt;
    private String latestKnownVersion;

    private boolean autoUpdate;

    /**
     * Set before an uninstall starts and cleared only once the files are gone.
     *
     * <p>Removing an entry from Burp's list makes Burp reload every extension,
     * this one included, which tears down the very thread doing the uninstall.
     * The flag is what lets the next start finish the job instead of leaving
     * files behind.</p>
     */
    private boolean pendingRemoval;

    /**
     * True when the whole repository tree was installed rather than one file,
     * which is how script extensions get their sibling modules. The recorded
     * SHA-256 then belongs to the downloaded archive, not to a single file on
     * disk, so integrity checking is presence-only.
     */
    private boolean archiveInstall;

    /**
     * True for this manager's own entry, once it has taken over managing itself.
     *
     * <p>It is the one extension whose file cannot be replaced in place: Burp
     * holds the jar it loaded open, so on Windows overwriting it fails. Its live
     * file therefore carries the version in its name and each update registers a
     * new path.</p>
     */
    private boolean selfManaged;

    /** Previously installed versions kept on disk, newest last. */
    private List<String> retainedVersions = new ArrayList<>();

    /** Not persisted — recomputed at runtime by the update checker. */
    private transient UpdateStatus status = UpdateStatus.UNKNOWN;
    private transient String statusDetail;

    public RepoRef repoRef() {
        return RepoRef.parse(owner + "/" + repo);
    }

    public String id() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String owner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public String repo() {
        return repo;
    }

    public void setRepo(String repo) {
        this.repo = repo;
    }

    public String displayName() {
        return displayName == null || displayName.isBlank() ? repo : displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public SourceType sourceType() {
        return sourceType;
    }

    public void setSourceType(SourceType sourceType) {
        this.sourceType = sourceType;
    }

    public String assetPattern() {
        return assetPattern;
    }

    public void setAssetPattern(String assetPattern) {
        this.assetPattern = assetPattern;
    }

    public String repoFilePath() {
        return repoFilePath;
    }

    public void setRepoFilePath(String repoFilePath) {
        this.repoFilePath = repoFilePath;
    }

    public String trackedBranch() {
        return trackedBranch;
    }

    public void setTrackedBranch(String trackedBranch) {
        this.trackedBranch = trackedBranch;
    }

    public boolean includePrereleases() {
        return includePrereleases;
    }

    public void setIncludePrereleases(boolean includePrereleases) {
        this.includePrereleases = includePrereleases;
    }

    public String pinnedVersion() {
        return pinnedVersion;
    }

    public void setPinnedVersion(String pinnedVersion) {
        this.pinnedVersion = pinnedVersion;
    }

    public boolean isPinned() {
        return pinnedVersion != null && !pinnedVersion.isBlank();
    }

    public String installedVersion() {
        return installedVersion;
    }

    public void setInstalledVersion(String installedVersion) {
        this.installedVersion = installedVersion;
    }

    public String installedRef() {
        return installedRef;
    }

    public void setInstalledRef(String installedRef) {
        this.installedRef = installedRef;
    }

    public String installedPath() {
        return installedPath;
    }

    public void setInstalledPath(String installedPath) {
        this.installedPath = installedPath;
    }

    public String sha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public long installedAssetSize() {
        return installedAssetSize;
    }

    public void setInstalledAssetSize(long installedAssetSize) {
        this.installedAssetSize = installedAssetSize;
    }

    public ExtensionType extensionType() {
        return extensionType;
    }

    public void setExtensionType(ExtensionType extensionType) {
        this.extensionType = extensionType;
    }

    public String installedAt() {
        return installedAt;
    }

    public void setInstalledAt(String installedAt) {
        this.installedAt = installedAt;
    }

    public String lastCheckedAt() {
        return lastCheckedAt;
    }

    public void setLastCheckedAt(String lastCheckedAt) {
        this.lastCheckedAt = lastCheckedAt;
    }

    public String latestKnownVersion() {
        return latestKnownVersion;
    }

    public void setLatestKnownVersion(String latestKnownVersion) {
        this.latestKnownVersion = latestKnownVersion;
    }

    public boolean autoUpdate() {
        return autoUpdate;
    }

    public void setAutoUpdate(boolean autoUpdate) {
        this.autoUpdate = autoUpdate;
    }

    public boolean archiveInstall() {
        return archiveInstall;
    }

    public void setArchiveInstall(boolean archiveInstall) {
        this.archiveInstall = archiveInstall;
    }

    public boolean selfManaged() {
        return selfManaged;
    }

    public void setSelfManaged(boolean selfManaged) {
        this.selfManaged = selfManaged;
    }

    public boolean pendingRemoval() {
        return pendingRemoval;
    }

    public void setPendingRemoval(boolean pendingRemoval) {
        this.pendingRemoval = pendingRemoval;
    }

    public List<String> retainedVersions() {
        if (retainedVersions == null) {
            retainedVersions = new ArrayList<>();
        }
        return retainedVersions;
    }

    public void setRetainedVersions(List<String> retainedVersions) {
        this.retainedVersions = retainedVersions == null ? new ArrayList<>() : new ArrayList<>(retainedVersions);
    }

    public UpdateStatus status() {
        return status == null ? UpdateStatus.UNKNOWN : status;
    }

    public void setStatus(UpdateStatus status) {
        this.status = status;
    }

    public String statusDetail() {
        return statusDetail;
    }

    public void setStatusDetail(String statusDetail) {
        this.statusDetail = statusDetail;
    }

    @Override
    public String toString() {
        return displayName() + " [" + owner + "/" + repo + " " + installedVersion + "]";
    }
}
