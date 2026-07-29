package com.creep33.burpcem.install;

import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.RepoRef;
import com.creep33.burpcem.model.SourceType;

/** Everything the Add dialog collects before an install is confirmed. */
public final class InstallRequest {

    private final RepoRef repo;
    private final SourceType sourceType;
    private final String displayName;
    private final ExtensionType extensionType;

    // RELEASE_ASSET
    private final String assetPattern;
    private final boolean includePrereleases;
    private final String pinnedVersion;

    // REPO_FILE
    private final String branch;
    private final String filePath;

    private final boolean autoUpdate;

    private InstallRequest(Builder builder) {
        this.repo = builder.repo;
        this.sourceType = builder.sourceType;
        this.displayName = builder.displayName;
        this.extensionType = builder.extensionType;
        this.assetPattern = builder.assetPattern;
        this.includePrereleases = builder.includePrereleases;
        this.pinnedVersion = builder.pinnedVersion;
        this.branch = builder.branch;
        this.filePath = builder.filePath;
        this.autoUpdate = builder.autoUpdate;
    }

    public static Builder builder(RepoRef repo) {
        return new Builder(repo);
    }

    public RepoRef repo() {
        return repo;
    }

    public SourceType sourceType() {
        return sourceType;
    }

    public String displayName() {
        return displayName == null || displayName.isBlank() ? repo.repo() : displayName;
    }

    public ExtensionType extensionType() {
        return extensionType;
    }

    public String assetPattern() {
        return assetPattern;
    }

    public boolean includePrereleases() {
        return includePrereleases;
    }

    public String pinnedVersion() {
        return pinnedVersion;
    }

    public String branch() {
        return branch;
    }

    public String filePath() {
        return filePath;
    }

    public boolean autoUpdate() {
        return autoUpdate;
    }

    public static final class Builder {
        private final RepoRef repo;
        private SourceType sourceType = SourceType.RELEASE_ASSET;
        private String displayName;
        private ExtensionType extensionType = ExtensionType.JAVA;
        private String assetPattern;
        private boolean includePrereleases;
        private String pinnedVersion;
        private String branch;
        private String filePath;
        private boolean autoUpdate;

        private Builder(RepoRef repo) {
            this.repo = repo;
        }

        public Builder sourceType(SourceType value) {
            this.sourceType = value;
            return this;
        }

        public Builder displayName(String value) {
            this.displayName = value;
            return this;
        }

        public Builder extensionType(ExtensionType value) {
            this.extensionType = value;
            return this;
        }

        public Builder assetPattern(String value) {
            this.assetPattern = value;
            return this;
        }

        public Builder includePrereleases(boolean value) {
            this.includePrereleases = value;
            return this;
        }

        public Builder pinnedVersion(String value) {
            this.pinnedVersion = value;
            return this;
        }

        public Builder branch(String value) {
            this.branch = value;
            return this;
        }

        public Builder filePath(String value) {
            this.filePath = value;
            return this;
        }

        public Builder autoUpdate(boolean value) {
            this.autoUpdate = value;
            return this;
        }

        public InstallRequest build() {
            return new InstallRequest(this);
        }
    }
}
