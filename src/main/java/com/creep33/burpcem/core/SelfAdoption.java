package com.creep33.burpcem.core;

import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.Manifest;
import com.creep33.burpcem.model.RepoRef;
import com.creep33.burpcem.store.InstallPaths;
import com.creep33.burpcem.util.Versions;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Decides whether this manager should take over managing itself.
 *
 * <p>The point is self-update: an extension Burp loaded from a jar you
 * downloaded by hand can never update itself, because nothing knows where it
 * came from. Once the copy under the managed install directory is the one Burp
 * loads, new releases are just an ordinary update.</p>
 *
 * <p>The decision is separated from the doing so it can be tested. Every reason
 * to decline is explicit — this ends with removing an entry the user added
 * themselves, so it must not happen by accident.</p>
 */
public final class SelfAdoption {

    /** The repository this manager updates itself from. */
    public static final RepoRef REPO = RepoRef.parse("creep33/Community-Extensions");

    /** How long to wait before retrying after a failed attempt. */
    static final long RETRY_BACKOFF_MILLIS = 6L * 60 * 60 * 1000;

    /** Why adoption is or is not going to be attempted. */
    public enum Decision {
        ADOPT("Taking over management of this extension"),
        DISABLED("Self-management is switched off in Settings"),
        ALREADY_MANAGED("This extension is already the managed copy"),
        UNKNOWN_LOCATION("Burp did not say which file this extension was loaded from"),
        BACKING_OFF("A recent attempt failed; not retrying yet");

        private final String explanation;

        Decision(String explanation) {
            this.explanation = explanation;
        }

        public String explanation() {
            return explanation;
        }

        public boolean shouldAdopt() {
            return this == ADOPT;
        }
    }

    private SelfAdoption() {
    }

    /**
     * @param ownJarPath   where Burp loaded this extension from
     * @param paths        the managed install directory
     * @param manifest     what is currently installed
     * @param selfManage   the user's setting
     * @param retryAfter   epoch millis before which not to retry, or 0
     * @param now          current epoch millis
     */
    public static Decision decide(String ownJarPath, InstallPaths paths, Manifest manifest,
                                  boolean selfManage, long retryAfter, long now) {
        if (!selfManage) {
            return Decision.DISABLED;
        }
        if (ownJarPath == null || ownJarPath.isBlank()) {
            return Decision.UNKNOWN_LOCATION;
        }
        // The decisive test, and the reason this cannot loop: once Burp is
        // loading the managed copy, there is nothing left to do.
        if (paths.isManagedPath(ownJarPath)) {
            return Decision.ALREADY_MANAGED;
        }
        // A manifest entry whose file is gone means a previous adoption left
        // things half done; treat that as needing another go rather than as done.
        InstalledExtension existing = manifest.byId(REPO.id()).orElse(null);
        if (existing != null && existing.installedPath() != null
                && Files.isRegularFile(Path.of(existing.installedPath()))
                && !existing.pendingRemoval()) {
            return Decision.ALREADY_MANAGED;
        }
        if (retryAfter > now) {
            return Decision.BACKING_OFF;
        }
        return Decision.ADOPT;
    }

    /**
     * Whether a published release is worth adopting.
     *
     * <p>Guards against a locally built copy being silently replaced by an older
     * published one, which would look like the extension downgrading itself for
     * no reason.</p>
     */
    public static boolean isWorthAdopting(String releaseVersion, String runningVersion) {
        return Versions.isAtLeast(releaseVersion, runningVersion);
    }
}
