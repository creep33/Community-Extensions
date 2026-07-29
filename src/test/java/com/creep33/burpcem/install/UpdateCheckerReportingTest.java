package com.creep33.burpcem.install;

import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.UpdateStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateCheckerReportingTest {

    private static InstalledExtension named(String name) {
        InstalledExtension extension = new InstalledExtension();
        extension.setId("owner__" + name);
        extension.setOwner("owner");
        extension.setRepo(name);
        extension.setDisplayName(name);
        return extension;
    }

    private static UpdateChecker.Result result(String name, UpdateStatus status) {
        return new UpdateChecker.Result(named(name), status, "v1", null, null);
    }

    @Test
    void extensionsThatCouldNotBeCheckedAreListedSeparately() {
        List<UpdateChecker.Result> results = List.of(
                result("checked", UpdateStatus.OK),
                result("skippedOne", UpdateStatus.RATE_LIMITED),
                result("skippedTwo", UpdateStatus.RATE_LIMITED),
                result("broken", UpdateStatus.ERROR));

        assertEquals(List.of("skippedOne", "skippedTwo"), UpdateChecker.rateLimited(results));
    }

    @Test
    void nothingIsReportedAsSkippedWhenTheSweepCompleted() {
        assertTrue(UpdateChecker.rateLimited(List.of(
                result("a", UpdateStatus.OK),
                result("b", UpdateStatus.UPDATE_AVAILABLE))).isEmpty());
    }

    @Test
    void aRateLimitedResultIsNotAnUpdateAndNotUpToDate() {
        UpdateChecker.Result skipped = result("a", UpdateStatus.RATE_LIMITED);

        assertFalse(skipped.hasUpdate());
        assertFalse(skipped.status() == UpdateStatus.OK,
                "an unchecked extension must never be reported as up to date");
    }

    // --------------------------------------------------------- applying to the model

    @Test
    void theNewVersionReachesTheObjectTheTableShows() {
        // The Latest column read the in-memory snapshot while the check only
        // wrote the new version to a manifest reloaded from disk, so the status
        // said "Update available" next to a stale version number.
        InstalledExtension extension = named("ext");
        extension.setInstalledVersion("1.0.0");
        extension.setLatestKnownVersion("1.0.0");
        UpdateChecker.Result result = new UpdateChecker.Result(
                extension, UpdateStatus.UPDATE_AVAILABLE, "1.1.0", "installed 1.0.0, available 1.1.0", null);

        UpdateChecker.applyToModel(List.of(result));

        assertEquals("1.1.0", extension.latestKnownVersion());
        assertEquals(UpdateStatus.UPDATE_AVAILABLE, extension.status());
        assertEquals("installed 1.0.0, available 1.1.0", extension.statusDetail());
        assertEquals("1.0.0", extension.installedVersion(), "the installed version must not move");
    }

    @Test
    void aCheckThatLearnedNothingLeavesTheLastKnownVersionAlone() {
        InstalledExtension extension = named("ext");
        extension.setLatestKnownVersion("1.0.0");
        UpdateChecker.Result result = new UpdateChecker.Result(
                extension, UpdateStatus.ERROR, null, "boom", null);

        UpdateChecker.applyToModel(List.of(result));

        assertEquals("1.0.0", extension.latestKnownVersion(),
                "a failed check must not erase what was known before");
        assertEquals(UpdateStatus.ERROR, extension.status());
    }

    @Test
    void theStatusLabelSaysWhyItWasNotChecked() {
        assertTrue(UpdateStatus.RATE_LIMITED.label().toLowerCase().contains("not checked"));
        assertTrue(UpdateStatus.RATE_LIMITED.label().toLowerCase().contains("rate limit"));
    }
}
