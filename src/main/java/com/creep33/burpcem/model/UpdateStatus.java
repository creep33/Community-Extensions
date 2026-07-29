package com.creep33.burpcem.model;

/** Status shown in the manager table for each installed extension. */
public enum UpdateStatus {

    UNKNOWN("Not checked"),

    /**
     * The check could not run because GitHub's rate limit was reached. Kept
     * distinct from {@link #OK} and {@link #UNKNOWN} on purpose: "not checked"
     * must never be reported as "up to date".
     */
    RATE_LIMITED("Not checked: GitHub rate limit"),

    OK("Up to date"),
    UPDATE_AVAILABLE("Update available"),
    PINNED("Pinned"),

    /** The installed file is missing, or its hash no longer matches the manifest. */
    BROKEN("Broken"),

    /**
     * The remote tag did not change but the asset behind it did. This is a
     * tampering signal, not a normal update, and is never installed silently.
     */
    ASSET_CHANGED("Asset changed under same tag"),

    ERROR("Check failed");

    private final String label;

    UpdateStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
