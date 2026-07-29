package com.creep33.burpcem.model;

/** One binary asset attached to a GitHub release. */
public final class AssetInfo {

    private final String name;
    private final String downloadUrl;
    private final long size;

    public AssetInfo(String name, String downloadUrl, long size) {
        this.name = name;
        this.downloadUrl = downloadUrl;
        this.size = size;
    }

    public String name() {
        return name;
    }

    public String downloadUrl() {
        return downloadUrl;
    }

    public long size() {
        return size;
    }

    @Override
    public String toString() {
        return name + " (" + humanSize() + ")";
    }

    public String humanSize() {
        if (size < 1024) {
            return size + " B";
        }
        if (size < 1024 * 1024) {
            return String.format("%.1f KB", size / 1024.0);
        }
        return String.format("%.1f MB", size / (1024.0 * 1024.0));
    }
}
