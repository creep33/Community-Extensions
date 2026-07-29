package com.creep33.burpcem.install;

import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.ReleaseInfo;

/** A concrete file to download: the outcome of resolving a repo to a version. */
public final class ResolvedTarget {

    private final String version;
    private final String ref;
    private final String downloadUrl;
    private final String fileName;
    private final ExtensionType type;
    private final ReleaseInfo release;
    private final long expectedSize;
    private final String archiveEntryPath;

    public ResolvedTarget(String version, String ref, String downloadUrl, String fileName,
                          ExtensionType type, ReleaseInfo release, long expectedSize) {
        this(version, ref, downloadUrl, fileName, type, release, expectedSize, null);
    }

    public ResolvedTarget(String version, String ref, String downloadUrl, String fileName,
                          ExtensionType type, ReleaseInfo release, long expectedSize,
                          String archiveEntryPath) {
        this.version = version;
        this.ref = ref;
        this.downloadUrl = downloadUrl;
        this.fileName = fileName;
        this.type = type;
        this.release = release;
        this.expectedSize = expectedSize;
        this.archiveEntryPath = archiveEntryPath;
    }

    /** Human-facing version label, also used as the install directory name. */
    public String version() {
        return version;
    }

    /** Exact git ref this came from: a tag name, or a full commit SHA. */
    public String ref() {
        return ref;
    }

    public String downloadUrl() {
        return downloadUrl;
    }

    public String fileName() {
        return fileName;
    }

    public ExtensionType type() {
        return type;
    }

    /** The release this came from, or {@code null} for repository files. */
    public ReleaseInfo release() {
        return release;
    }

    public long expectedSize() {
        return expectedSize;
    }

    /**
     * When set, the download is a repository archive and this is the path of the
     * extension's entry point inside it. Script extensions need their sibling
     * modules, so the whole tree is installed rather than one file.
     */
    public String archiveEntryPath() {
        return archiveEntryPath;
    }

    public boolean isArchive() {
        return archiveEntryPath != null;
    }
}
