package com.creep33.burpcem.store;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * User-level settings, held in whatever {@link PreferenceStore} it is given. In
 * Burp that is {@link FilePreferenceStore}, i.e. {@code settings.json} in the
 * managed directory, because Burp's own preferences do not outlive a self-update
 * or a restart — see that class for the measurements.
 *
 * <p>The GitHub token is stored <b>in clear text</b> on disk. Anyone who can
 * read the settings file can read the token. The settings dialog says so; a
 * fine-grained read-only token is the right choice.</p>
 */
public final class Settings {

    private static final String PREFIX = "burpcem.";

    private static final String KEY_INSTALL_DIR = PREFIX + "installDir";
    private static final String KEY_TOKEN = PREFIX + "githubToken";
    private static final String KEY_CHECK_ON_STARTUP = PREFIX + "checkOnStartup";
    private static final String KEY_INCLUDE_PRERELEASES = PREFIX + "includePrereleases";
    private static final String KEY_MAX_DOWNLOAD_MB = PREFIX + "maxDownloadMb";
    private static final String KEY_RETAINED_VERSIONS = PREFIX + "retainedVersions";
    private static final String KEY_PROXY_HOST = PREFIX + "proxyHost";
    private static final String KEY_PROXY_PORT = PREFIX + "proxyPort";
    private static final String KEY_SELF_MANAGE = PREFIX + "selfManage";
    private static final String KEY_SELF_ADOPT_RETRY_AT = PREFIX + "selfAdoptRetryAt";

    public static final int DEFAULT_MAX_DOWNLOAD_MB = 200;
    public static final int DEFAULT_RETAINED_VERSIONS = 3;

    private final PreferenceStore store;

    public Settings(PreferenceStore store) {
        this.store = store;
    }

    /**
     * Every key this class owns. A {@link PreferenceStore} cannot enumerate
     * itself, so migrating between two stores needs the list stated here.
     */
    public static List<String> keys() {
        return List.of(
                KEY_INSTALL_DIR,
                KEY_TOKEN,
                KEY_CHECK_ON_STARTUP,
                KEY_INCLUDE_PRERELEASES,
                KEY_MAX_DOWNLOAD_MB,
                KEY_RETAINED_VERSIONS,
                KEY_PROXY_HOST,
                KEY_PROXY_PORT,
                KEY_SELF_MANAGE,
                KEY_SELF_ADOPT_RETRY_AT);
    }

    public Path installRoot() {
        String raw = store.getString(KEY_INSTALL_DIR);
        if (raw == null || raw.isBlank()) {
            return InstallPaths.defaultLocation().root();
        }
        return Paths.get(raw).toAbsolutePath().normalize();
    }

    public void setInstallRoot(Path path) {
        if (path == null) {
            store.delete(KEY_INSTALL_DIR);
        } else {
            store.setString(KEY_INSTALL_DIR, path.toAbsolutePath().normalize().toString());
        }
    }

    public InstallPaths paths() {
        return new InstallPaths(installRoot());
    }

    /** Empty string when no token is configured. Never log this value. */
    public String githubToken() {
        String raw = store.getString(KEY_TOKEN);
        return raw == null ? "" : raw.trim();
    }

    public void setGithubToken(String token) {
        if (token == null || token.isBlank()) {
            store.delete(KEY_TOKEN);
        } else {
            store.setString(KEY_TOKEN, token.trim());
        }
    }

    public boolean checkOnStartup() {
        return getBoolean(KEY_CHECK_ON_STARTUP, true);
    }

    public void setCheckOnStartup(boolean value) {
        store.setString(KEY_CHECK_ON_STARTUP, Boolean.toString(value));
    }

    public boolean includePrereleases() {
        return getBoolean(KEY_INCLUDE_PRERELEASES, false);
    }

    public void setIncludePrereleases(boolean value) {
        store.setString(KEY_INCLUDE_PRERELEASES, Boolean.toString(value));
    }

    public int maxDownloadMb() {
        return getInt(KEY_MAX_DOWNLOAD_MB, DEFAULT_MAX_DOWNLOAD_MB, 1, 4096);
    }

    public void setMaxDownloadMb(int value) {
        store.setString(KEY_MAX_DOWNLOAD_MB, Integer.toString(value));
    }

    public long maxDownloadBytes() {
        return (long) maxDownloadMb() * 1024L * 1024L;
    }

    public int retainedVersions() {
        return getInt(KEY_RETAINED_VERSIONS, DEFAULT_RETAINED_VERSIONS, 1, 20);
    }

    public void setRetainedVersions(int value) {
        store.setString(KEY_RETAINED_VERSIONS, Integer.toString(value));
    }

    public String proxyHost() {
        String raw = store.getString(KEY_PROXY_HOST);
        return raw == null ? "" : raw.trim();
    }

    public int proxyPort() {
        return getInt(KEY_PROXY_PORT, 0, 0, 65535);
    }

    public void setProxy(String host, int port) {
        if (host == null || host.isBlank() || port <= 0) {
            store.delete(KEY_PROXY_HOST);
            store.delete(KEY_PROXY_PORT);
        } else {
            store.setString(KEY_PROXY_HOST, host.trim());
            store.setString(KEY_PROXY_PORT, Integer.toString(port));
        }
    }

    public boolean hasProxy() {
        return !proxyHost().isEmpty() && proxyPort() > 0;
    }

    /**
     * Whether this manager should install and update itself from its own GitHub
     * releases, replacing the copy you added by hand.
     */
    public boolean selfManage() {
        return getBoolean(KEY_SELF_MANAGE, true);
    }

    public void setSelfManage(boolean value) {
        store.setString(KEY_SELF_MANAGE, Boolean.toString(value));
    }

    /**
     * Epoch millis before which self-adoption should not be retried. Stops a
     * failing attempt from spending API calls on every Burp start.
     */
    public long selfAdoptRetryAt() {
        String raw = store.getString(KEY_SELF_ADOPT_RETRY_AT);
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void setSelfAdoptRetryAt(long epochMillis) {
        store.setString(KEY_SELF_ADOPT_RETRY_AT, Long.toString(epochMillis));
    }

    private boolean getBoolean(String key, boolean fallback) {
        String raw = store.getString(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return Boolean.parseBoolean(raw.trim());
    }

    private int getInt(String key, int fallback, int min, int max) {
        String raw = store.getString(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
