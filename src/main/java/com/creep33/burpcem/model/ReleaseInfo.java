package com.creep33.burpcem.model;

import java.util.Collections;
import java.util.List;

/** A GitHub release, reduced to the fields this extension uses. */
public final class ReleaseInfo {

    private final String tagName;
    private final String name;
    private final String publishedAt;
    private final boolean prerelease;
    private final boolean draft;
    private final String htmlUrl;
    private final List<AssetInfo> assets;

    public ReleaseInfo(String tagName, String name, String publishedAt, boolean prerelease, boolean draft,
                       String htmlUrl, List<AssetInfo> assets) {
        this.tagName = tagName;
        this.name = name;
        this.publishedAt = publishedAt;
        this.prerelease = prerelease;
        this.draft = draft;
        this.htmlUrl = htmlUrl;
        this.assets = assets == null ? Collections.emptyList() : List.copyOf(assets);
    }

    public String tagName() {
        return tagName;
    }

    public String name() {
        return name;
    }

    /** ISO-8601 timestamp as returned by GitHub, used only for ordering. */
    public String publishedAt() {
        return publishedAt;
    }

    public boolean prerelease() {
        return prerelease;
    }

    public boolean draft() {
        return draft;
    }

    public String htmlUrl() {
        return htmlUrl;
    }

    public List<AssetInfo> assets() {
        return assets;
    }

    @Override
    public String toString() {
        return tagName + (prerelease ? " (prerelease)" : "");
    }
}
