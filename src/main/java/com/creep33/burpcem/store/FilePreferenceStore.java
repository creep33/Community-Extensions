package com.creep33.burpcem.store;

import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@link PreferenceStore} backed by a JSON file this extension owns.
 *
 * <p>This exists because Burp's own preferences do not survive us. Burp scopes
 * {@code api.persistence().preferences()} to the extension entry it loaded, and
 * both halves of that identity change on every release: the display name carries
 * the version, and a self-update has to register a new jar path because Burp
 * holds the running one open. Measured against Burp's user configuration, no
 * {@code burpcem.*} key was ever written to disk — settings lived only as long
 * as the extension object, so a self-update or a Burp restart silently dropped
 * the GitHub token and every other setting.</p>
 *
 * <p>The file sits at the <em>default</em> install location, not the configured
 * one: the install directory is itself a setting, so reading it from the file it
 * would select is circular.</p>
 *
 * <p>Writes go to a temporary file which is then moved into place, so a crash
 * mid-write cannot truncate the settings. The token is stored in clear text, as
 * it was in Burp's configuration; {@link #harden} narrows the file to its owner
 * where the filesystem allows it, but a fine-grained read-only token is still
 * the right choice.</p>
 */
public final class FilePreferenceStore implements PreferenceStore {

    private final Path file;
    private final Map<String, String> values = new TreeMap<>();
    /** Warnings raised before a log exists — see {@link #useLog}. */
    private final List<String> pending = new ArrayList<>();
    private final boolean startedEmpty;

    private Log log = Log.noop();
    private boolean logAttached;

    public FilePreferenceStore(Path file) {
        this.file = file.toAbsolutePath().normalize();
        this.startedEmpty = !Files.exists(this.file);
        load();
    }

    /** The location that does not depend on any setting. */
    public static Path defaultFile() {
        return InstallPaths.defaultLocation().root().resolve("settings.json");
    }

    public static FilePreferenceStore atDefaultLocation() {
        return new FilePreferenceStore(defaultFile());
    }

    public Path file() {
        return file;
    }

    /**
     * Attaches the real log and replays anything that went wrong before it
     * existed. Settings have to be readable before the log file's directory is
     * known, so this store is built first and told where to complain later.
     */
    public synchronized void useLog(Log log) {
        this.log = log;
        this.logAttached = true;
        pending.forEach(log::warn);
        pending.clear();
    }

    @Override
    public synchronized String getString(String key) {
        return values.get(key);
    }

    @Override
    public synchronized void setString(String key, String value) {
        if (value == null) {
            delete(key);
            return;
        }
        if (value.equals(values.get(key))) {
            return;
        }
        values.put(key, value);
        save();
    }

    @Override
    public synchronized void delete(String key) {
        if (values.remove(key) != null) {
            save();
        }
    }

    /**
     * Copies {@code keys} out of {@code legacy} the first time this file is
     * used, so an upgrade keeps whatever Burp still holds in memory from the
     * session that is running now.
     *
     * <p>Migrated keys are then dropped from {@code legacy}: leaving the token
     * behind would keep a second clear-text copy in Burp's configuration for a
     * store nothing reads any more.</p>
     *
     * @return the number of keys carried over
     */
    public synchronized int migrateOnceFrom(PreferenceStore legacy, Collection<String> keys) {
        if (!startedEmpty || !values.isEmpty()) {
            return 0;
        }
        Map<String, String> carried = new LinkedHashMap<>();
        for (String key : keys) {
            String value = legacy.getString(key);
            if (value != null && !value.isBlank()) {
                carried.put(key, value);
            }
        }
        if (carried.isEmpty()) {
            return 0;
        }
        values.putAll(carried);
        if (!save()) {
            // Nothing was persisted, so the legacy copy is all there is. Keep it.
            values.clear();
            return 0;
        }
        carried.keySet().forEach(legacy::delete);
        return carried.size();
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return;
            }
            Type type = new TypeToken<LinkedHashMap<String, String>>() {
            }.getType();
            Map<String, String> loaded = Json.gson().fromJson(raw, type);
            if (loaded != null) {
                loaded.forEach((key, value) -> {
                    if (key != null && value != null) {
                        values.put(key, value);
                    }
                });
            }
        } catch (IOException | RuntimeException e) {
            // Starting from defaults would quietly wipe the file on the next
            // write, so say so loudly rather than treat it as an empty store.
            warn("Ignoring unreadable " + file.getFileName() + ": " + e.getMessage()
                    + ". Settings fall back to their defaults and will be overwritten on the next change.");
        }
    }

    /** @return true when the file now holds the current values */
    private boolean save() {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            values.forEach(root::addProperty);
            Files.writeString(tmp, Json.gson().toJson(root), StandardCharsets.UTF_8);
            harden(tmp);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            warn("Could not save " + file + ": " + e.getMessage()
                    + ". Settings will be lost when Burp closes.");
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // Nothing useful to do; the next save overwrites it.
            }
            return false;
        }
    }

    /**
     * Narrows a freshly written file to its owner. Applied before the move, so
     * the file is never briefly readable by others under its final name.
     *
     * <p>Best effort on purpose: a filesystem that supports neither POSIX modes
     * nor ACLs is not a reason to refuse to save.</p>
     */
    private void harden(Path path) {
        try {
            if (Files.getFileAttributeView(path, PosixFileAttributeView.class) != null) {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
                return;
            }
            AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (acl != null) {
                UserPrincipal owner = Files.getOwner(path);
                acl.setAcl(List.of(AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(owner)
                        .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                        .build()));
            }
        } catch (IOException | RuntimeException e) {
            warn("Could not restrict permissions on " + path.getFileName() + ": " + e.getMessage()
                    + ". The GitHub token is stored in clear text, so check who can read the file.");
        }
    }

    private void warn(String message) {
        if (logAttached) {
            log.warn(message);
        } else if (pending.size() < 20) {
            pending.add(message);
        }
    }
}
