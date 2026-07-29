package com.creep33.burpcem.install;

import com.creep33.burpcem.burp.BurpExtensionRegistry;
import com.creep33.burpcem.model.InstalledExtension;

import java.util.List;

/** What an install, update or rollback ended up doing. */
public final class InstallOutcome {

    private final InstalledExtension extension;
    private final BurpExtensionRegistry.Report registration;
    private final boolean firstInstall;
    private final List<String> warnings;

    public InstallOutcome(InstalledExtension extension, BurpExtensionRegistry.Report registration,
                          boolean firstInstall) {
        this(extension, registration, firstInstall, List.of());
    }

    public InstallOutcome(InstalledExtension extension, BurpExtensionRegistry.Report registration,
                          boolean firstInstall, List<String> warnings) {
        this.extension = extension;
        this.registration = registration;
        this.firstInstall = firstInstall;
        this.warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    /**
     * Things that went through but that the user needs to know about — an
     * incomplete tree, a missing interpreter. Not errors; the install happened.
     */
    public List<String> warnings() {
        return warnings;
    }

    public InstalledExtension extension() {
        return extension;
    }

    /** Null when Burp's extension list did not need to be touched at all. */
    public BurpExtensionRegistry.Report registration() {
        return registration;
    }

    public boolean firstInstall() {
        return firstInstall;
    }
}
