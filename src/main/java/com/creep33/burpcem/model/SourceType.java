package com.creep33.burpcem.model;

/** Where the extension file comes from inside the GitHub repository. */
public enum SourceType {

    /** A binary asset attached to a GitHub release. */
    RELEASE_ASSET,

    /** A file checked into the repository tree, tracked on a branch. */
    REPO_FILE
}
