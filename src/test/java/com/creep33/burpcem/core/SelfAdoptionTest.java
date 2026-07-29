package com.creep33.burpcem.core;

import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.Manifest;
import com.creep33.burpcem.store.InstallPaths;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Self-adoption is the only thing that writes to Burp's configuration without
 * being asked, and it ends by removing an entry the user added themselves. Every
 * condition is pinned down here — above all the one that makes it stop.
 */
class SelfAdoptionTest {

    @TempDir
    Path tempDir;

    private InstallPaths paths;
    private static final long NOW = 1_700_000_000_000L;

    @BeforeEach
    void setUp() {
        paths = new InstallPaths(tempDir.resolve("managed"));
    }

    private String handAddedJar() {
        return tempDir.resolve("Downloads").resolve("burp-community-extensions-0.9.0.jar").toString();
    }

    private Path managedJar() {
        return paths.versionedLiveFile(SelfAdoption.REPO.id(), "0.9.0", ".jar");
    }

    private Manifest manifestWithSelf(Path installedAt) throws IOException {
        Files.createDirectories(installedAt.getParent());
        Files.writeString(installedAt, "jar");
        InstalledExtension self = new InstalledExtension();
        self.setId(SelfAdoption.REPO.id());
        self.setOwner(SelfAdoption.REPO.owner());
        self.setRepo(SelfAdoption.REPO.repo());
        self.setInstalledPath(installedAt.toString());
        self.setSelfManaged(true);
        Manifest manifest = new Manifest();
        manifest.put(self);
        return manifest;
    }

    @Test
    void aHandAddedCopyIsAdopted() {
        assertEquals(SelfAdoption.Decision.ADOPT,
                SelfAdoption.decide(handAddedJar(), paths, new Manifest(), true, 0, NOW));
    }

    @Test
    void theManagedCopyDoesNothing() {
        // The termination condition. Once Burp loads the managed jar there is
        // nothing to do, so the reload an adoption causes cannot restart it.
        assertEquals(SelfAdoption.Decision.ALREADY_MANAGED,
                SelfAdoption.decide(managedJar().toString(), paths, new Manifest(), true, 0, NOW));
    }

    @Test
    void adoptionRunsAtMostOnce() throws IOException {
        String ownPath = handAddedJar();
        assertTrue(SelfAdoption.decide(ownPath, paths, new Manifest(), true, 0, NOW).shouldAdopt());

        // After it has run, the manifest holds the managed copy. Even though
        // Burp is still running the hand-added jar this time round, a second
        // adoption must not happen.
        Manifest after = manifestWithSelf(managedJar());
        assertEquals(SelfAdoption.Decision.ALREADY_MANAGED,
                SelfAdoption.decide(ownPath, paths, after, true, 0, NOW));
    }

    @Test
    void aManifestEntryWhoseFileVanishedIsAdoptedAgain() {
        InstalledExtension self = new InstalledExtension();
        self.setId(SelfAdoption.REPO.id());
        self.setOwner(SelfAdoption.REPO.owner());
        self.setRepo(SelfAdoption.REPO.repo());
        self.setInstalledPath(managedJar().toString());   // never written to disk
        Manifest manifest = new Manifest();
        manifest.put(self);

        assertEquals(SelfAdoption.Decision.ADOPT,
                SelfAdoption.decide(handAddedJar(), paths, manifest, true, 0, NOW));
    }

    @Test
    void anEntryBeingUninstalledIsNotTreatedAsManaged() throws IOException {
        Manifest manifest = manifestWithSelf(managedJar());
        manifest.byId(SelfAdoption.REPO.id()).orElseThrow().setPendingRemoval(true);

        assertEquals(SelfAdoption.Decision.ADOPT,
                SelfAdoption.decide(handAddedJar(), paths, manifest, true, 0, NOW));
    }

    @Test
    void theSettingIsHonoured() {
        assertEquals(SelfAdoption.Decision.DISABLED,
                SelfAdoption.decide(handAddedJar(), paths, new Manifest(), false, 0, NOW));
    }

    @Test
    void nothingHappensWhenBurpDoesNotSayWhereWeCameFrom() {
        // Without a path there is no entry to remove, and guessing would mean
        // removing something that belongs to the user.
        assertEquals(SelfAdoption.Decision.UNKNOWN_LOCATION,
                SelfAdoption.decide(null, paths, new Manifest(), true, 0, NOW));
        assertEquals(SelfAdoption.Decision.UNKNOWN_LOCATION,
                SelfAdoption.decide("  ", paths, new Manifest(), true, 0, NOW));
    }

    @Test
    void aRecentFailureIsNotRetriedImmediately() {
        assertEquals(SelfAdoption.Decision.BACKING_OFF,
                SelfAdoption.decide(handAddedJar(), paths, new Manifest(), true, NOW + 1000, NOW));
        assertEquals(SelfAdoption.Decision.ADOPT,
                SelfAdoption.decide(handAddedJar(), paths, new Manifest(), true, NOW - 1000, NOW));
    }

    @Test
    void everyDecisionExplainsItself() {
        for (SelfAdoption.Decision decision : SelfAdoption.Decision.values()) {
            assertFalse(decision.explanation().isBlank(), decision + " needs an explanation");
        }
    }

    // ------------------------------------------------------------- versions

    @Test
    void aNewerOrEqualReleaseIsWorthAdopting() {
        assertTrue(SelfAdoption.isWorthAdopting("0.9.0", "0.9.0"));
        assertTrue(SelfAdoption.isWorthAdopting("v1.0.0", "0.9.0"));
        assertTrue(SelfAdoption.isWorthAdopting("0.10.0", "0.9.0"));
    }

    @Test
    void aLocallyBuiltCopyIsNotDowngradedToAnOlderRelease() {
        assertFalse(SelfAdoption.isWorthAdopting("0.8.0", "0.9.0"));
        assertFalse(SelfAdoption.isWorthAdopting("v0.9.0", "1.0.0"));
    }
}
