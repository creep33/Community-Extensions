package com.creep33.burpcem.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/** Layout of the directory this manager owns on disk. */
public final class InstallPaths {

    public static final String DEFAULT_DIR_NAME = ".burp-community-extensions";

    private final Path root;

    public InstallPaths(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public static InstallPaths defaultLocation() {
        return new InstallPaths(Paths.get(System.getProperty("user.home"), DEFAULT_DIR_NAME));
    }

    public Path root() {
        return root;
    }

    public Path manifestFile() {
        return root.resolve("manifest.json");
    }

    public Path lockFile() {
        return root.resolve("manifest.lock");
    }

    public Path extensionsDir() {
        return root.resolve("extensions");
    }

    public Path cacheDir() {
        return root.resolve("cache");
    }

    public Path backupsDir() {
        return root.resolve("backups");
    }

    public Path logsDir() {
        return root.resolve("logs");
    }

    public Path etagCacheFile() {
        return cacheDir().resolve("etags.json");
    }

    public Path extensionDir(String id) {
        return extensionsDir().resolve(sanitize(id));
    }

    /**
     * The path Burp is pointed at, and which never changes for the lifetime of
     * an installed extension.
     *
     * <p>This matters more than it looks: Burp's configuration import can only
     * append entries, never remove them, so every change of path would leave a
     * dead entry behind in Burp's extension list. Keeping the file name fixed
     * means an extension is registered exactly once, at first install, and
     * updates and rollbacks just swap the bytes underneath.</p>
     */
    public Path currentFile(String id, String fileSuffix) {
        return currentDir(id).resolve(sanitize(id) + fileSuffix);
    }

    /**
     * Live file whose name carries the version, for the one extension that
     * cannot be replaced in place: this manager itself. Burp holds the jar it
     * loaded open, so each self-update has to land on a new path and be
     * re-registered.
     */
    public Path versionedLiveFile(String id, String version, String fileSuffix) {
        return currentDir(id).resolve(sanitize(id) + "-" + sanitize(version) + fileSuffix);
    }

    /**
     * Directory holding what Burp loads. For a single-file extension it holds
     * that one file; for a script extension it holds the extracted repository
     * tree, because the entry point needs its sibling modules to import.
     */
    public Path currentDir(String id) {
        return extensionDir(id).resolve("current");
    }

    /** Archive of downloaded versions, kept so rollback needs no network. */
    public Path versionsDir(String id) {
        return extensionDir(id).resolve("versions");
    }

    public Path versionDir(String id, String version) {
        return versionsDir(id).resolve(sanitize(version));
    }

    /** Creates every directory this manager writes to. */
    public void createDirectories() throws IOException {
        Files.createDirectories(root);
        Files.createDirectories(extensionsDir());
        Files.createDirectories(cacheDir());
        Files.createDirectories(backupsDir());
        Files.createDirectories(logsDir());
    }

    /**
     * True when {@code candidate} lives inside the managed tree. Used to tell
     * our own entries in the Burp configuration apart from the user's.
     *
     * <p>Deliberately lenient: an unparseable path returns {@code false}, so an
     * entry we cannot understand is treated as the user's and left alone.</p>
     */
    public boolean isManagedPath(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        try {
            Path path = Paths.get(candidate).toAbsolutePath().normalize();
            return path.startsWith(root);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Maps arbitrary text (repo names, git tags) onto a safe single path
     * segment. Tags such as {@code release/1.0} must not create nested
     * directories or escape the install root.
     */
    static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "_";
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (char c : raw.toCharArray()) {
            boolean safe = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            out.append(safe ? c : '_');
        }
        String result = out.toString();
        // Strip leading dots so we never produce "." or ".." and never hide the directory.
        while (result.startsWith(".")) {
            result = "_" + result.substring(1);
        }
        if (isReservedOnWindows(result)) {
            result = "_" + result;
        }
        return result.isEmpty() ? "_" : result;
    }

    private static boolean isReservedOnWindows(String name) {
        String base = name.toUpperCase(Locale.ROOT);
        int dot = base.indexOf('.');
        if (dot >= 0) {
            base = base.substring(0, dot);
        }
        switch (base) {
            case "CON":
            case "PRN":
            case "AUX":
            case "NUL":
                return true;
            default:
                return base.matches("(COM|LPT)[1-9]");
        }
    }
}
