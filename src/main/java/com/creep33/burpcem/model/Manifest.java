package com.creep33.burpcem.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Root of the on-disk inventory of extensions installed by this manager. */
public final class Manifest {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private List<InstalledExtension> extensions = new ArrayList<>();

    public int schemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(int schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public List<InstalledExtension> extensions() {
        if (extensions == null) {
            extensions = new ArrayList<>();
        }
        return extensions;
    }

    public void setExtensions(List<InstalledExtension> extensions) {
        this.extensions = extensions == null ? new ArrayList<>() : new ArrayList<>(extensions);
    }

    public Optional<InstalledExtension> byId(String id) {
        return extensions().stream().filter(e -> e.id() != null && e.id().equals(id)).findFirst();
    }

    public boolean contains(RepoRef ref) {
        return byId(ref.id()).isPresent();
    }

    public void put(InstalledExtension extension) {
        extensions().removeIf(e -> e.id() != null && e.id().equals(extension.id()));
        extensions().add(extension);
    }

    public boolean remove(String id) {
        return extensions().removeIf(e -> e.id() != null && e.id().equals(id));
    }
}
