package com.creep33.burpcem.burp;

import com.creep33.burpcem.util.Log;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportGuardTest {

    @TempDir
    Path tempDir;

    private ImportGuard guard() {
        return guard("1.0.0");
    }

    private ImportGuard guard(String version) {
        return new ImportGuard(tempDir.resolve("guard.json"), Log.noop(), version);
    }

    @Test
    void theFirstImportIsAllowed() {
        assertEquals(ImportGuard.Decision.ALLOWED, guard().check());
    }

    @Test
    void aSecondImportInsideTheCooldownIsRefused() {
        ImportGuard guard = guard();
        Instant now = Instant.now();
        guard.recordImport(now);

        assertEquals(ImportGuard.Decision.COOLDOWN_ACTIVE,
                guard.check(now.plusSeconds(ImportGuard.COOLDOWN.toSeconds() - 1)));
        assertEquals(ImportGuard.Decision.ALLOWED,
                guard.check(now.plusSeconds(ImportGuard.COOLDOWN.toSeconds() + 1)));
    }

    @Test
    void theWindowCeilingStopsASlowLoop() {
        ImportGuard guard = guard();
        Instant now = Instant.now();
        // Spaced past the cooldown but still inside the window: what a loop
        // throttled by the cooldown would look like.
        long spacing = ImportGuard.COOLDOWN.toSeconds() + 1;
        for (int i = 0; i < ImportGuard.MAX_IMPORTS_PER_WINDOW; i++) {
            guard.recordImport(now.plusSeconds(spacing * i));
        }
        Instant next = now.plusSeconds(spacing * ImportGuard.MAX_IMPORTS_PER_WINDOW);
        assertTrue(next.isBefore(now.plus(ImportGuard.WINDOW)),
                "the ceiling must be reachable inside the window, or it never fires");

        assertEquals(ImportGuard.Decision.WINDOW_EXHAUSTED, guard.check(next));
        assertEquals(ImportGuard.Decision.ALLOWED,
                guard.check(now.plus(ImportGuard.WINDOW).plusSeconds(1)));
    }

    @Test
    void trippingBlocksEverythingUntilCleared() {
        ImportGuard guard = guard();
        guard.trip("because");

        assertTrue(guard.isTripped());
        assertEquals(ImportGuard.Decision.TRIPPED, guard.check());

        guard.reset();
        assertFalse(guard.isTripped());
        assertEquals(ImportGuard.Decision.ALLOWED, guard.check());
    }

    @Test
    void stateSurvivesTheReloadAnImportCauses() {
        // The whole point of persisting: an import reloads this extension, so an
        // in-memory guard would be reset by the very event it guards against.
        ImportGuard first = guard();
        first.recordImport();

        assertEquals(ImportGuard.Decision.COOLDOWN_ACTIVE, guard().check());
    }

    @Test
    void aTrippedBreakerAlsoSurvivesAReload() {
        guard().trip("duplicated entries");

        ImportGuard reloaded = guard();
        assertTrue(reloaded.isTripped());
        assertEquals("duplicated entries", reloaded.trippedReason());
    }

    @Test
    void aBreakerTrippedByAnOlderBuildDoesNotDisableTheFixedOne() {
        // Otherwise a bug fixed in a later release leaves every user who hit it
        // with an extension that silently refuses to do its job forever.
        guard("1.0.0").trip("the bug that 1.0.0 had");

        ImportGuard upgraded = guard("1.1.0");

        assertFalse(upgraded.isTripped());
        assertEquals(ImportGuard.Decision.ALLOWED, upgraded.check());
    }

    @Test
    void aBreakerTrippedByThisSameBuildStaysTripped() {
        guard("1.0.0").trip("something this build did");

        assertTrue(guard("1.0.0").isTripped());
    }

    @Test
    void theLiftedBlockIsAlsoLiftedOnDisk() {
        guard("1.0.0").trip("old bug");
        guard("1.1.0");

        // A third load, back at the newer version, must not resurrect it.
        assertFalse(guard("1.1.0").isTripped());
    }

    @Test
    void everyRefusalExplainsItself() {
        ImportGuard guard = guard();
        for (ImportGuard.Decision decision : ImportGuard.Decision.values()) {
            String explanation = guard.explain(decision);
            if (decision == ImportGuard.Decision.ALLOWED) {
                assertTrue(explanation.isEmpty());
            } else {
                assertFalse(explanation.isBlank(), decision + " must be explainable to the user");
            }
        }
    }
}
