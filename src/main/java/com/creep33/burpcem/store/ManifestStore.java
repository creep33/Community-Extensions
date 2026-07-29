package com.creep33.burpcem.store;

import com.creep33.burpcem.model.Manifest;
import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

/**
 * Reads and writes {@code manifest.json}.
 *
 * <p>Writes go to a temporary file and are then moved into place, so a crash
 * mid-write cannot leave a truncated manifest. An advisory file lock is taken
 * only for the duration of a read-modify-write, which lets a second Burp
 * instance work against the same directory without deadlocking.</p>
 */
public final class ManifestStore {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ISO_INSTANT;

    private final InstallPaths paths;
    private final Log log;

    public ManifestStore(InstallPaths paths, Log log) {
        this.paths = paths;
        this.log = log;
    }

    public static String now() {
        return TIMESTAMP.format(Instant.now());
    }

    /** Loads the manifest, returning an empty one when the file does not exist. */
    public Manifest load() throws IOException {
        Path file = paths.manifestFile();
        if (!Files.exists(file)) {
            recoverOrphanTemp(file);
        }
        if (!Files.exists(file)) {
            return new Manifest();
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return new Manifest();
        }
        try {
            Manifest manifest = Json.gson().fromJson(raw, Manifest.class);
            if (manifest == null) {
                return new Manifest();
            }
            migrate(manifest);
            return manifest;
        } catch (JsonSyntaxException e) {
            // Never silently discard the user's inventory: keep a copy and start clean.
            Path quarantine = file.resolveSibling("manifest.corrupt-" + System.currentTimeMillis() + ".json");
            Files.copy(file, quarantine, StandardCopyOption.REPLACE_EXISTING);
            log.error("manifest.json is not valid JSON, moved a copy to " + quarantine, e);
            return new Manifest();
        }
    }

    public void save(Manifest manifest) throws IOException {
        paths.createDirectories();
        manifest.setSchemaVersion(Manifest.CURRENT_SCHEMA_VERSION);
        Path file = paths.manifestFile();
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        String json = Json.gson().toJson(manifest);
        Files.writeString(tmp, json, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Runs {@code mutation} against a freshly loaded manifest and saves the
     * result, holding the directory lock for the whole read-modify-write.
     *
     * @return the manifest as saved
     */
    public synchronized Manifest mutate(Consumer<Manifest> mutation) throws IOException {
        paths.createDirectories();
        try (FileChannel channel = FileChannel.open(paths.lockFile(),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            Manifest manifest = load();
            mutation.accept(manifest);
            save(manifest);
            return manifest;
        }
    }

    /** Salvages a {@code .tmp} left behind by a crash between write and move. */
    private void recoverOrphanTemp(Path file) {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        if (!Files.exists(tmp)) {
            return;
        }
        try {
            String raw = Files.readString(tmp, StandardCharsets.UTF_8);
            Json.gson().fromJson(raw, Manifest.class);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            log.warn("Recovered manifest.json from an interrupted write");
        } catch (IOException | JsonSyntaxException e) {
            log.warn("Ignoring unusable manifest.json.tmp: " + e.getMessage());
        }
    }

    private void migrate(Manifest manifest) {
        int version = manifest.schemaVersion();
        if (version > Manifest.CURRENT_SCHEMA_VERSION) {
            log.warn("manifest.json was written by a newer version of this extension (schema "
                    + version + " > " + Manifest.CURRENT_SCHEMA_VERSION + "). Unknown fields will be dropped on save.");
            return;
        }
        // No migrations yet — schema 1 is the first release. Future versions add
        // their upgrade steps here, in order.
        manifest.setSchemaVersion(Manifest.CURRENT_SCHEMA_VERSION);
    }
}
